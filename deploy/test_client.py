"""Local-only regression checks. No database or customer files are required."""
import re
import tempfile
import unittest
from pathlib import Path

import client


class ClientTest(unittest.TestCase):
    def test_fresh_install(self):
        with tempfile.TemporaryDirectory() as tmp:
            folders = [Path(tmp) / name for name in ("client_a", "client_b")]
            configs = []
            for folder in folders:
                name = folder.name
                client.init(folder, name)
                cfg = folder / f"client-{name}.properties"
                props = dict(line.split("=", 1) for line in cfg.read_text().splitlines())
                configs.append(props)
                sql = (folder / "init.sql").read_text()
                self.assertTrue(sql.startswith(f"CREATE DATABASE `delta_client_{name}` "))
                self.assertNotRegex(sql, r"(?im)^\s*(?:DROP|DELETE|TRUNCATE|UPDATE|REPLACE)\b")
                self.assertEqual(set(re.findall(r"INSERT INTO `(\w+)`", sql)), {"admin", "sys_config"})
                self.assertNotIn((folder / "admin.txt").read_text().splitlines()[1], sql)
                self.assertIn(props["spring.datasource.password"], (folder / "account.sql").read_text())
                self.assertNotIn("guokegames", sql + cfg.read_text())
                self.assertEqual(len(props["aes.key"]), 32)
                with self.assertRaises(SystemExit):
                    client.init(folder, name)
                self.assertEqual(sql, (folder / "init.sql").read_text())
            for key in ("spring.datasource.url", "spring.datasource.password", "spring.data.redis.password",
                        "aes.key", "jwt.secret", "pay.kf.token-secret", "file.upload.path"):
                self.assertNotEqual(configs[0][key], configs[1][key], key)

    def test_entity_columns(self):
        schema = (client.HERE / "schema.sql").read_text()
        tables = dict(re.findall(r"CREATE TABLE `(\w+)` \((.*?)\) ENGINE", schema, re.S))
        for table, changes in re.findall(r"ALTER TABLE `?(\w+)`?\s+([^;]+);", schema):
            tables[table] += changes
        for path in (client.ROOT / "delta-game").glob("*/src/main/**/*.java"):
            source = path.read_text()
            match = re.search(r'@TableName\("`?(\w+)`?"', source)
            if not match:
                continue
            table = match[1]
            self.assertIn(table, tables)
            fields = re.findall(r"((?:\s*@\w+(?:\([^\n]*\))?\s*)*)private \w+ (\w+);", source)
            for annotations, field in fields:
                if re.search(r"exist\s*=\s*false", annotations):
                    continue
                column = re.sub(r"([A-Z])", r"_\1", field).lower()
                self.assertTrue(re.search(rf"(?:^\s*`|ADD COLUMN `?){column}`?\s", tables[table], re.M),
                                f"{table}.{column}")


if __name__ == "__main__":
    unittest.main()
