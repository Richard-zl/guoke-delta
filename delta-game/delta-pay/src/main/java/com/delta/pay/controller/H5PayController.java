package com.delta.pay.controller;

import com.delta.common.domain.R;
import com.delta.common.dto.OrderCouponView;
import com.delta.common.enums.OrderStatusEnum;
import com.delta.common.exception.BusinessException;
import com.delta.common.service.CouponService;
import com.delta.order.entity.Order;
import com.delta.order.service.OrderService;
import com.delta.pay.config.WxPayConfiguration;
import com.delta.pay.domain.H5OrderView;
import com.delta.pay.domain.PayTokenPayload;
import com.delta.pay.dto.H5OauthRequest;
import com.delta.pay.dto.H5PrepayRequest;
import com.delta.pay.entity.Payment;
import com.delta.pay.service.ComboPayRules;
import com.delta.pay.service.MpJsapiSignService;
import com.delta.pay.service.MpOAuthService;
import com.delta.pay.service.PayTokenService;
import com.delta.pay.service.PaymentService;
import com.delta.pay.service.WxJsapiPayHelper;
import com.delta.pay.wxkf.WxKfService;
import com.delta.user.entity.Wallet;
import com.delta.user.service.WalletService;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayWithRequestPaymentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/**
 * 客服会话 H5 支付页后端接口：服务号 snsapi_base 授权 → 只读查单 → 服务号 JSAPI 预下单 → JSSDK 签名。
 * 均通过 payToken 鉴权（见 {@link PayTokenService}），不依赖登录态；已在 SecurityConfig 放行 /pay/h5/**。
 */
@Slf4j
@RestController
@RequestMapping("/pay/h5")
@RequiredArgsConstructor
public class H5PayController {

    private final PayTokenService payTokenService;
    private final OrderService orderService;
    private final PaymentService paymentService;
    private final WalletService walletService;
    private final CouponService couponService;
    private final MpOAuthService mpOAuthService;
    private final MpJsapiSignService mpJsapiSignService;
    private final WxJsapiPayHelper wxJsapiPayHelper;
    private final ObjectProvider<JsapiServiceExtension> jsapiServiceExtensionProvider;
    private final ObjectProvider<WxPayConfiguration> wxPayConfigurationProvider;

    /**
     * 独立于受 wx.pay.enabled 约束的 {@link WxPayConfiguration}：H5 网页授权跳转（snsapi_base）
     * 只需要服务号 appid，不依赖支付证书是否配置，与 {@link MpOAuthService} 保持一致的读取方式。
     */
    @Value("${wx.mp.appid:}")
    private String mpAppId;

    /** 与客服消息使用同一份配置，跳转页把 token 写回已上线 H5 能识别的 hash 路由 */
    @Value("${pay.kf.h5-pay-base-url:}")
    private String h5PayBaseUrl;

    /**
     * 客服菜单打开的中转页。链接本身没有 #，避免微信丢掉 token；
     * 页面再跳到 /h5/#/pages/order/h5pay?token=，已发布的支付页不用改。
     */
    @GetMapping(value = "/open", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> open() {
        String base = WxKfService.h5HashBase(h5PayBaseUrl);
        String html = """
                <!DOCTYPE html>
                <html lang="zh-CN"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>订单支付</title></head><body>
                <p id="tip">正在打开支付页...</p>
                <script>
                  var token = new URLSearchParams(location.search).get('token') || '';
                  var base = %s;
                  if (!token || !base) {
                    document.getElementById('tip').textContent = '链接无效，请回到小程序重新发起支付';
                  } else {
                    var join = base.indexOf('?') >= 0 ? '&' : '?';
                    location.replace(base + join + 'token=' + encodeURIComponent(token));
                  }
                </script>
                </body></html>
                """.formatted(jsString(base));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .header("Cache-Control", "no-store")
                .body(html);
    }

    /** 供 H5 页拼接微信网页授权跳转链接使用；未配置时返回空串，前端据此提示联系客服 */
    @GetMapping("/mp-appid")
    public R<Map<String, String>> mpAppId() {
        Map<String, String> data = new HashMap<>();
        data.put("appId", mpAppId == null ? "" : mpAppId);
        return R.ok(data);
    }

    @PostMapping("/oauth")
    public R<Map<String, String>> oauth(@RequestBody H5OauthRequest request) {
        String openid = mpOAuthService.codeToOpenid(request.getCode());
        Map<String, String> data = new HashMap<>();
        data.put("openid", openid);
        return R.ok(data);
    }

    @GetMapping("/order")
    public R<H5OrderView> order(@RequestParam String token) {
        PayTokenPayload payload = payTokenService.verify(token);
        if (PayTokenPayload.BIZ_RECHARGE.equals(payload.bizType())) {
            return R.ok(buildRechargeView(payload));
        }
        Order order = requirePendingOrder(payload.orderId());

        OrderCouponView couponView = couponService.buildOrderCouponView(order.getUserCouponId(), order.getAmount());
        ComboPayRules.Split split = previewSplit(payload, order.getAmount());
        H5OrderView view = new H5OrderView(
                order.getId(),
                order.getOrderNo(),
                order.getProductName(),
                order.getAmount(),
                order.getStatus(),
                order.getPayDeadline(),
                couponView.getCouponName(),
                couponView.getCouponDiscountAmount(),
                order.getMemberLevelName(),
                order.getMemberDiscountAmount(),
                null,
                split.balanceDeduct(),
                split.wechatPay());
        return R.ok(view);
    }

    /**
     * 用户在微信里取消支付时立刻解开组合支付冻结。
     * 订单仍保持待支付，下次再付会重新冻结。
     */
    @PostMapping("/release")
    public R<Void> release(@RequestBody H5PrepayRequest request) {
        if (request.getToken() == null || request.getToken().isBlank()) {
            return R.fail("token不能为空");
        }
        PayTokenPayload payload = payTokenService.verify(request.getToken());
        if (PayTokenPayload.BIZ_RECHARGE.equals(payload.bizType())) {
            return R.ok();
        }
        paymentService.releaseComboPayment(payload.orderId(), "用户取消支付");
        return R.ok();
    }

    @PostMapping("/prepay")
    public R<Map<String, String>> prepay(@RequestBody H5PrepayRequest request) {
        if (request.getOpenid() == null || request.getOpenid().isBlank()) {
            return R.fail("openid不能为空");
        }
        JsapiServiceExtension jsapiServiceExtension = jsapiServiceExtensionProvider.getIfAvailable();
        WxPayConfiguration wxPayConfiguration = wxPayConfigurationProvider.getIfAvailable();
        if (jsapiServiceExtension == null || wxPayConfiguration == null) {
            return R.fail("微信支付未启用，请联系客服");
        }
        String mpAppId = wxPayConfiguration.getMpAppId();
        if (mpAppId == null || mpAppId.isBlank()) {
            return R.fail("服务号未配置，暂无法完成支付，请联系客服");
        }

        PayTokenPayload payload = payTokenService.verify(request.getToken());
        if (PayTokenPayload.BIZ_RECHARGE.equals(payload.bizType())) {
            return prepayRecharge(jsapiServiceExtension, wxPayConfiguration, mpAppId, payload, request.getOpenid());
        }
        Order order = requirePendingOrder(payload.orderId());

        try {
            Payment payment = payload.useBalance()
                    ? paymentService.prepareComboPayment(order.getId(), payload.userId())
                    : paymentService.createWxPayment(order.getId(), payload.userId());
            String description = (order.getProductName() != null && !order.getProductName().isEmpty())
                    ? order.getProductName() : "订单支付";
            PrepayWithRequestPaymentResponse response = wxJsapiPayHelper.createPrepayOrder(jsapiServiceExtension,
                    wxPayConfiguration, payment, mpAppId, request.getOpenid(), description);

            payment.setWxPrepayId(response.getPackageVal().replace("prepay_id=", ""));
            payment.setPayChannel("MP_H5");
            paymentService.updateById(payment);

            Map<String, String> payParams = toPayParams(response, mpAppId);
            BigDecimal wechatPay = payment.getAmount() == null ? BigDecimal.ZERO : payment.getAmount();
            BigDecimal balanceDeduct = order.getAmount().subtract(wechatPay);
            if (balanceDeduct.signum() < 0) {
                balanceDeduct = BigDecimal.ZERO;
            }
            payParams.put("wechatPayAmount", wechatPay.toPlainString());
            payParams.put("balanceDeductAmount", balanceDeduct.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            return R.ok(payParams);
        } catch (BusinessException e) {
            if (e.getCode() == 4010) {
                return R.fail(4010, e.getMessage());
            }
            return R.fail(e.getMessage());
        } catch (ServiceException e) {
            log.error("H5服务号JSAPI下单失败, orderId={}, code={}", order.getId(), e.getErrorCode(), e);
            if ("ORDERPAID".equals(e.getErrorCode())) {
                return R.fail(4010, "该订单已支付，请勿重复支付");
            }
            return R.fail("发起微信支付失败，请稍后重试");
        } catch (Exception e) {
            log.error("H5服务号JSAPI下单失败, orderId={}", order.getId(), e);
            return R.fail("发起微信支付失败，请稍后重试");
        }
    }

    @GetMapping("/jsconfig")
    public R<Map<String, String>> jsconfig(@RequestParam String url) {
        return R.ok(mpJsapiSignService.sign(url));
    }

    /**
     * 调起支付必须带 appId。jweixin 的 chooseWXPay 不会把 wx.config 里的 appId 传给微信，
     * 客户端会报「调用支付JSAPI缺少参数：appId」。
     */
    private Map<String, String> toPayParams(PrepayWithRequestPaymentResponse response, String mpAppId) {
        Map<String, String> payParams = new HashMap<>();
        String appId = response.getAppId();
        payParams.put("appId", appId == null || appId.isBlank() ? mpAppId : appId);
        payParams.put("timeStamp", response.getTimeStamp());
        payParams.put("nonceStr", response.getNonceStr());
        payParams.put("package", response.getPackageVal());
        payParams.put("signType", response.getSignType());
        payParams.put("paySign", response.getPaySign());
        return payParams;
    }

    /** 充值 H5 页复用订单展示结构：商品名固定为账户充值，倒计时用 token 过期时间。 */
    private H5OrderView buildRechargeView(PayTokenPayload payload) {
        Payment payment = paymentService.getById(payload.orderId());
        if (payment == null || !"WALLET_RECHARGE".equals(payment.getBizType())
                || !payload.userId().equals(payment.getUserId())) {
            throw new BusinessException("充值单不存在");
        }
        String status;
        if ("PAYING".equals(payment.getStatus())) {
            status = OrderStatusEnum.PENDING_PAYMENT.name();
        } else if ("PAID".equals(payment.getStatus())) {
            status = OrderStatusEnum.PAID.name();
        } else {
            status = "CLOSED";
        }
        LocalDateTime deadline = LocalDateTime.ofInstant(Instant.ofEpochSecond(payload.exp()), ZoneId.systemDefault());
        return new H5OrderView(payment.getId(), payment.getPaymentNo(), "账户充值", payment.getAmount(),
                status, deadline, null, null, null, null, payment.getGiftAmount(),
                BigDecimal.ZERO, payment.getAmount());
    }

    /** 用已创建的充值支付单向服务号发起 JSAPI，不新建小程序支付单。 */
    private R<Map<String, String>> prepayRecharge(JsapiServiceExtension jsapiServiceExtension,
                                                   WxPayConfiguration wxPayConfiguration,
                                                   String mpAppId,
                                                   PayTokenPayload payload,
                                                   String openid) {
        Payment payment = paymentService.requirePayingRecharge(payload.orderId(), payload.userId());
        try {
            PrepayWithRequestPaymentResponse response = wxJsapiPayHelper.createPrepayOrder(jsapiServiceExtension,
                    wxPayConfiguration, payment, mpAppId, openid, "账户充值");
            payment.setWxPrepayId(response.getPackageVal().replace("prepay_id=", ""));
            payment.setPayChannel("MP_H5");
            paymentService.updateById(payment);

            return R.ok(toPayParams(response, mpAppId));
        } catch (ServiceException e) {
            log.error("H5充值下单失败, paymentId={}, code={}", payment.getId(), e.getErrorCode(), e);
            if ("ORDERPAID".equals(e.getErrorCode())) {
                return R.fail(4010, "该充值已支付，请勿重复支付");
            }
            return R.fail("发起微信支付失败，请稍后重试");
        } catch (Exception e) {
            log.error("H5充值下单失败, paymentId={}", payment.getId(), e);
            return R.fail("发起微信支付失败，请稍后重试");
        }
    }

    /**
     * 校验订单存在且仍处于待支付状态——这是每次业务操作都必须重新核验的主防线（Spec §5.1），
     * payToken 本身不作废，全靠此处的订单状态兜底防止重复支付/滥用。
     */
    /** 配置写入脚本时转义，避免 base 里的引号或标签打断页面 */
    private static String jsString(String value) {
        String raw = value == null ? "" : value;
        return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("<", "\\u003c").replace(">", "\\u003e") + "\"";
    }

    /**
     * 按当前可用余额预估抵扣。useBalance 为 false 时余额抵扣为 0，微信付整单。
     * 这里只展示，真正冻结发生在预下单。
     */
    private ComboPayRules.Split previewSplit(PayTokenPayload payload, BigDecimal orderAmount) {
        if (!payload.useBalance()) {
            return new ComboPayRules.Split(BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP), orderAmount);
        }
        Wallet wallet = walletService.getByUserId(payload.userId());
        BigDecimal balance = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal frozen = wallet == null || wallet.getFrozenAmount() == null ? BigDecimal.ZERO : wallet.getFrozenAmount();
        return ComboPayRules.deduct(orderAmount, balance.subtract(frozen));
    }

    private Order requirePendingOrder(Long orderId) {
        Order order = orderService.getById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        if (OrderStatusEnum.PENDING_PAYMENT.name().equals(order.getStatus())) {
            return order;
        }
        if (OrderStatusEnum.PAID.name().equals(order.getStatus())) {
            throw new BusinessException(4010, "该订单已支付，请勿重复支付");
        }
        throw new BusinessException("订单状态已变更，请返回小程序查看");
    }
}
