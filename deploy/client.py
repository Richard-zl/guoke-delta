"""Generate files only. Never connect to a database or deployment host."""
import argparse
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent


def init(folder, name):
    if folder.exists():
        raise SystemExit("客户目录已存在，拒绝覆盖配置或重新生成密钥")
    password = secrets.token_urlsafe(18)
    hashed = subprocess.check_output(
        ["htpasswd", "-niBC", "12", "admin"], input=password + "\n", text=True
    ).strip().split(":", 1)[1]
    if not re.fullmatch(r"\$2[aby]\$12\$[./a-zA-Z0-9]{53}", hashed):
        raise SystemExit("htpasswd 未生成有效的 BCrypt 哈希")
    props = (HERE / "client.properties.template").read_text().replace("@ID@", name)
    for key, size in [("AES", 16), ("JWT", 32), ("PAY", 32), ("REDIS", 24), ("DB", 24)]:
        props = props.replace("@" + key + "@", secrets.token_hex(size))
    db = "delta_client_" + name
    sql = (f"CREATE DATABASE `{db}` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;\n"
           f"USE `{db}`;\nSET NAMES utf8mb4;\n" + (HERE / "schema.sql").read_text()
           + "\nSTART TRANSACTION;\n" + (HERE / "defaults.sql").read_text()
           + "INSERT INTO `admin` (username,password,nickname,role) VALUES "
           + f"('admin','{hashed}','管理员','ADMIN');\nCOMMIT;\n")
    folder.mkdir(parents=True)
    (folder / f"client-{name}.properties").write_text(props)
    (folder / "init.sql").write_text(sql)
    db_password = next(line.split("=", 1)[1] for line in props.splitlines()
                       if line.startswith("spring.datasource.password="))
    # MySQL database-level GRANT treats _ as a wildcard by default.
    grant_db = db.replace("_", "\\_")
    (folder / "account.sql").write_text(
        f"CREATE USER 'dc_{name}'@'localhost' IDENTIFIED BY '{db_password}';\n"
        f"GRANT SELECT, INSERT, UPDATE, DELETE ON `{grant_db}`.* TO 'dc_{name}'@'localhost';\n")
    (folder / "admin.txt").write_text("admin\n" + password + "\n")


def copy_source(project, work):
    dest = work / project
    files = subprocess.check_output(["git", "ls-files", "-z", "--", project], cwd=ROOT)
    for item in files.decode().split("\0"):
        if not item:
            continue
        path = Path(item)
        if path.name.startswith((".env", "application", "._")) or "migration" in path.parts:
            continue
        if project == "delta-game" and path.name != "pom.xml" and "/src/main/" not in item:
            continue
        (work / path).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / path, work / path)
    return dest


def backend(work, out, name):
    src = copy_source("delta-game", work)
    module = src / "delta-admin"
    (module / "src/main/resources/application.properties").write_text(
        f"spring.config.import=file:./client-{name}.properties\n")
    subprocess.run(["mvn", "-Dmaven.test.skip=true", "package"], cwd=src, check=True)
    jar = module / "target/delta-admin.jar"
    with zipfile.ZipFile(jar) as archive:
        configs = [p for p in archive.namelist() if p.startswith("BOOT-INF/classes/application")]
        if configs != ["BOOT-INF/classes/application.properties"]:
            raise SystemExit("客户包配置检查失败")
    shutil.copyfile(jar, out / jar.name)


def frontend(work, out, props):
    domain, appid = props["client.domain"], props["wx.miniapp.appid"]
    if not re.fullmatch(r"(?:[a-z0-9][a-z0-9-]*\.)+[a-z]{2,}", domain) or not re.fullmatch(r"wx[0-9a-f]{16}", appid):
        raise SystemExit("请先填写有效的 client.domain 和 wx.miniapp.appid")
    env = {k: v for k, v in os.environ.items() if not k.startswith(("VITE_", "UNI_"))}
    env.update(VITE_APP_ENV="production", VITE_WS_BASE_URL=f"wss://{domain}/ws/chat",
               VITE_MP_APPID=appid, VITE_MP_ENV_VERSION="release", VITE_APP_TITLE="管理后台")
    for project in ["delta-mp", "delta-admin-ui"]:
        src = copy_source(project, work)
        # Customer builds only use the explicit production flag.
        env_js = src / ("utils/env.js" if project == "delta-mp" else "src/utils/env.js")
        env_js.write_text(re.sub(r"  return /test.*", "  return false", env_js.read_text()))
        (src / "node_modules").symlink_to(ROOT / project / "node_modules", target_is_directory=True)
        if project == "delta-mp":
            env["VITE_API_BASE_URL"] = f"https://{domain}/api"
            for filename in ["manifest.json", "project.config.json"]:
                path = src / filename
                data = json.loads(path.read_text())
                data.get("mp-weixin", data)["appid"] = appid
                path.write_text(json.dumps(data, ensure_ascii=False))
            for platform in ["mp-weixin", "h5"]:
                subprocess.run(["npm", "run", "build:" + platform], cwd=src, env=env, check=True)
                shutil.copytree(src / "dist/build" / platform, out / platform)
        else:
            env["VITE_API_BASE_URL"] = "/api"
            subprocess.run(["npm", "run", "build"], cwd=src, env=env, check=True)
            shutil.copytree(src / "dist", out / "admin")
    if json.loads((out / "mp-weixin/project.config.json").read_text())["appid"] != appid:
        raise SystemExit("小程序 AppID 不匹配")
    original = json.loads((ROOT / "delta-mp/project.config.json").read_text())["appid"]
    for platform in ("mp-weixin", "h5", "admin"):
        bundle = b"\n".join(p.read_bytes() for p in (out / platform).rglob("*")
                            if p.suffix in {".js", ".html", ".json", ".css"})
        if b"guokegames" in bundle or original.encode() in bundle:
            raise SystemExit(f"{platform} 中仍有原站配置")
        if f"wss://{domain}/ws/chat".encode() not in bundle:
            raise SystemExit(f"{platform} WebSocket 配置缺失")
        if platform != "admin" and (f"https://{domain}/api".encode() not in bundle
                                    or appid.encode() not in bundle):
            raise SystemExit(f"{platform} API 或 AppID 配置缺失")


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["init", "backend", "frontend"])
    parser.add_argument("name")
    args = parser.parse_args()
    name = args.name
    if not re.fullmatch("[a-z][a-z0-9_]{0,23}", name):
        parser.error("客户代号请用小写字母开头，限 24 位小写字母、数字和下划线")
    folder = HERE / "clients" / name
    if args.action == "init":
        init(folder, name)
    else:
        config = folder / f"client-{name}.properties"
        if not config.exists():
            parser.error("请先 init")
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            out = work / "output"
            out.mkdir()
            if args.action == "backend":
                backend(work, out, name)
            else:
                props = dict(line.split("=", 1) for line in config.read_text().splitlines()
                             if line.startswith(("client.domain=", "wx.miniapp.appid=")))
                frontend(work, out, props)
            dest = Path(tempfile.mkdtemp(prefix=args.action + "-", dir=folder))
            shutil.copytree(out, dest, dirs_exist_ok=True)
    print(dest if args.action != "init" else folder)


if __name__ == "__main__":
    main()
