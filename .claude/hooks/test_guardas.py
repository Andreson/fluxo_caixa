"""Rodar: python3 .claude/hooks/test_guardas.py"""
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("guardas.py")
J = "src/main/java/br/com/fluxocaixa/X.java"


class Guardas(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.raiz = Path(self.tmp.name).resolve()
        (self.raiz / "tmp").mkdir()

    def rodar(self, modo, evento):
        env = {**os.environ, "CLAUDE_PROJECT_DIR": str(self.raiz), "TMPDIR": str(self.raiz / "tmp")}
        r = subprocess.run([sys.executable, str(SCRIPT), modo], input=json.dumps(evento), text=True,
                           capture_output=True, env=env, check=True)
        saida = json.loads(r.stdout) if r.stdout.strip() else None
        self.assertNotIn("systemMessage", saida or {})
        return saida

    def pre(self, rel, texto="", campo="content"):
        return bool(self.rodar("pre", {"tool_input": {"file_path": str(self.raiz / rel), campo: texto}}))

    def criar(self, rel, texto="", quando=None):
        p = self.raiz / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(texto, encoding="utf-8")
        if quando:
            os.utime(p, (quando, quando))

    def test_fronteira_entre_bancos(self):
        mongo, jpa = "import com.mongodb.client.MongoClient;", "import jakarta.persistence.Entity;"
        self.assertTrue(self.pre(f"backend/core-api/{J}", mongo))
        self.assertTrue(self.pre(f"backend/reports-api/{J}", jpa, "new_string"))
        self.assertTrue(self.pre("backend/reports-api/pom.xml", "<artifactId>postgresql</artifactId>"))
        self.assertFalse(self.pre(f"backend/core-api/{J}", jpa))
        self.assertFalse(self.pre(f"backend/reports-api/{J}", mongo))

    def test_dinheiro(self):
        self.assertTrue(self.pre(f"backend/core-api/{J}", "private double valorBruto;"))
        self.assertTrue(self.pre(f"backend/core-api/{J}", "x = valor.doubleValue();"))
        self.assertFalse(self.pre(f"backend/core-api/{J}", "BigDecimal valor; double segundos;"))

    def test_log(self):
        self.assertTrue(self.pre(f"backend/core-api/{J}", 'log.info("novo {}", lancamento.getValor());'))
        self.assertFalse(self.pre(f"backend/core-api/{J}", 'log.warn("payload e valor inválidos {}", id);'))

    def test_apagar_lancamento(self):
        self.assertTrue(self.pre(f"backend/core-api/{J}", '"DELETE FROM lancamento_caixa"'))
        self.assertFalse(self.pre("backend/core-api/src/test/java/MigrationsIT.java", '"DELETE FROM lancamento_caixa"'))

    def test_arquivos_protegidos(self):
        self.assertTrue(self.pre("docs/openapi/core-api/swagger.yaml", "x"))
        self.assertTrue(self.pre("infra/.env", "x"))
        self.assertFalse(self.pre("infra/.env.example", "x"))
        self.assertTrue(self.pre("infra/a.txt", "-----BEGIN PRIVATE KEY" + "-----"))
        self.assertFalse(self.pre("README.md", "double valor e DELETE FROM lancamento_caixa"))

    def test_migration_so_bloqueia_depois_do_commit(self):
        rel = "backend/core-api/src/main/resources/db/migration/V1__a.sql"
        self.criar(rel, "select 1;")
        self.assertFalse(self.pre(rel, "select 2;"))
        git = ["git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false"]
        for args in (["init", "-q"], ["add", rel], ["commit", "-qm", "x"]):
            subprocess.run(git + args, cwd=self.raiz, check=True, capture_output=True)
        self.assertTrue(self.pre(rel, "select 2;"))
        self.assertFalse(self.pre(rel.replace("V1", "V2"), "select 2;"))

    def test_stop(self):
        self.assertIsNone(self.rodar("stop", {}))
        self.criar(f"backend/core-api/{J}", "class X {}", 1000)
        self.assertIn("última execução", self.rodar("stop", {})["reason"])
        self.assertIsNone(self.rodar("stop", {}), "não repete o mesmo aviso")
        self.criar("backend/core-api/target/surefire-reports/a.xml", "", 2000)
        self.assertIsNone(self.rodar("stop", {}))
        self.criar("backend/core-api/src/main/java/api/C.java", "class C {}", 1500)
        self.assertIn("swagger.yaml", self.rodar("stop", {})["reason"])
        self.assertIsNone(self.rodar("stop", {"stop_hook_active": True}))

    def test_session(self):
        self.assertIsNone(self.rodar("session", {}))
        self.criar("specs/001-fluxo-caixa-diario/tasks.md", "- [x] T001 A\n- [ ] T002 B\n")
        texto = self.rodar("session", {})["hookSpecificOutput"]["additionalContext"]
        self.assertIn("1/2", texto)
        self.assertIn("T002 B", texto)


if __name__ == "__main__":
    unittest.main()
