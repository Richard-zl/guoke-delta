package com.delta.admin.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.delta.common.annotation.OpLog;
import com.delta.common.domain.R;
import com.delta.pay.entity.RechargeGiftRule;
import com.delta.pay.service.RechargeGiftRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 充值满赠规则管理（仅 ADMIN，见 SecurityConfig 的 /admin/** 规则）
 */
@RestController
@RequestMapping("/admin/recharge-gift-rule")
@RequiredArgsConstructor
public class AdminRechargeGiftRuleController {

    private final RechargeGiftRuleService rechargeGiftRuleService;

    /** 全部规则（含停用），按门槛升序 */
    @GetMapping("/list")
    public R<List<RechargeGiftRule>> list() {
        return R.ok(rechargeGiftRuleService.list(new LambdaQueryWrapper<RechargeGiftRule>()
                .orderByAsc(RechargeGiftRule::getMinAmount)
                .orderByAsc(RechargeGiftRule::getSortOrder)));
    }

    @OpLog(module = "recharge-gift", operation = "新增充值满赠规则")
    @PostMapping
    public R<Void> create(@RequestBody RechargeGiftRule rule) {
        rule.setId(null);
        rechargeGiftRuleService.saveRule(rule);
        return R.ok();
    }

    @OpLog(module = "recharge-gift", operation = "修改充值满赠规则")
    @PutMapping
    public R<Void> update(@RequestBody RechargeGiftRule rule) {
        rechargeGiftRuleService.saveRule(rule);
        return R.ok();
    }

    @OpLog(module = "recharge-gift", operation = "启停充值满赠规则")
    @PutMapping("/{id}/status")
    public R<Void> updateStatus(@PathVariable Long id, @RequestParam("status") Integer status) {
        rechargeGiftRuleService.changeStatus(id, status);
        return R.ok();
    }

    @OpLog(module = "recharge-gift", operation = "删除充值满赠规则")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        rechargeGiftRuleService.removeById(id);
        return R.ok();
    }
}
