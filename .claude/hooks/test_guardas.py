"""Rodar: python3 .claude/hooks/test_guardas.py"""
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("guardas.py")
PACOTE = "src/main/java/br/com/fluxocaixa/x"
J = f"{PACOTE}/domain/services/X.java"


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

    def test_subpacotes(self):
        infra = "infrastructure"
        casos = [  # (nome, código, destino, pacotes errados)
            ("XController", "@RestController\nclass XController {}", "api/controllers", ["api", "api/dto", "api/support"]),
            ("XRequest", "record XRequest(String a) {}", "api/dto", ["api", "api/controllers"]),
            ("XResponse", "public class XResponse {}", "api/dto", ["api"]),
            ("Handler", "@RestControllerAdvice\nclass Handler {}", "api/support", ["api", "api/controllers"]),
            ("Registrar", "@Service\npublic class Registrar {}", "application/usecases", ["application", "application/dto"]),
            ("Porta", "public interface Porta {}", "application/usecases", ["application"]),
            ("Comando", "public record Comando(int a) {}", "application/dto", ["application", "application/usecases"]),
            ("Valor", "public record Valor(int a) {}", "domain/model", ["domain", "domain/services"]),
            ("Tipo", "public enum Tipo { A }", "domain/model", ["domain"]),
            ("Escritor", "public final class Escritor {}", "domain/services", ["domain", "domain/model"]),
            ("XException", "public class XException extends RuntimeException {}", "domain/exceptions", ["domain", "domain/model"]),
            ("YException", "class YException extends RuntimeException {}", "application/exceptions", ["application"]),
            ("ZException", "class ZException extends Exception {}", f"{infra}/messaging/exceptions", [f"{infra}/messaging"]),
            ("XProperties", "@ConfigurationProperties(\"a\")\nrecord XProperties(int a) {}", f"{infra}/security/model", [f"{infra}/security"]),
            ("Filtro", "@Component\nclass Filtro {}", f"{infra}/web", [f"{infra}/web/model"]),
        ]
        for base in ("persistence", "mongo"):
            p = f"{infra}/{base}"
            casos += [
                ("XEntity", "@Entity\npublic class XEntity {}", f"{p}/entities", [p, f"{p}/repositories"]),
                ("Lido", "public record Lido(int a) {}", f"{p}/entities", [p]),
                ("XRepository", "public interface XRepository extends A<B> {}", f"{p}/repositories", [p, f"{p}/entities"]),
                ("XConfig", "@Configuration\nclass XConfig {}", f"{p}/config", [p, f"{p}/repositories"]),
            ]
        for nome, codigo, certo, errados in casos:
            texto = f"package a;\n/** record e class Outro no comentário. */\n{codigo}\n"
            with self.subTest(nome, certo=certo):
                self.assertFalse(self.pre(f"backend/core-api/{PACOTE}/{certo}/{nome}.java", texto))
                self.assertFalse(self.pre(f"backend/core-api/{PACOTE}/{certo}/parte/{nome}.java", texto))
                for errado in errados:
                    rel = f"backend/core-api/{PACOTE}/{errado}/{nome}.java"
                    r = self.rodar("pre", {"tool_input": {"file_path": str(self.raiz / rel), "content": texto}})
                    motivo = (r or {}).get("hookSpecificOutput", {}).get("permissionDecisionReason", "")
                    self.assertTrue(motivo.endswith(f"o lugar é {certo}."), (errado, motivo))

    def test_subpacotes_fora_das_camadas(self):
        raiz = f"backend/core-api/{PACOTE}"
        self.assertFalse(self.pre(f"{raiz}/App.java", "@SpringBootApplication\npublic class App {}"))
        self.assertFalse(self.pre(f"{raiz}/Evento.java", "public record Evento(int a) {}"))
        self.assertTrue(self.pre(f"{raiz}/Servico.java", "public class Servico {}"))
        self.assertFalse(self.pre("backend/core-api/src/test/java/br/com/fluxocaixa/x/api/A.java", "record A() {}"))

    def test_dados_dentro_de_logica(self):
        caso = f"backend/core-api/{PACOTE}/application/usecases/Caso.java"
        dentro = "public class Caso {{\n    {}\n}}"
        self.assertTrue(self.pre(caso, dentro.format("public record Comando(int a) {}")))
        self.assertTrue(self.pre(caso, dentro.format("enum Status { A }")))
        self.assertFalse(self.pre(caso, dentro.format("private record Linha(int a) {}")))
        self.assertFalse(self.pre(caso, dentro.format('String s = """\n    record Falso(int a) {}\n    """;')))
        self.assertFalse(self.pre(f"backend/core-api/{PACOTE}/api/dto/R.java", "record R() {\n    record Item(int a) {}\n}"))

    def test_edicao_considera_o_arquivo_inteiro(self):
        rel = f"backend/core-api/{PACOTE}/api/dto/R.java"
        self.criar(rel, 'record R(int a) {\n    static final String P = "/a/**";\n}')
        def editar(antes, depois):
            return self.rodar("pre", {"tool_input": {
                "file_path": str(self.raiz / rel), "old_string": antes, "new_string": depois}})
        self.assertIsNone(editar("int a", "int b"))
        self.assertIsNotNone(editar("record R(int a)", "@RestController class R"))

    def test_stop_aponta_subpacote_e_papel_desconhecido(self):
        self.criar(f"backend/core-api/{PACOTE}/domain/Valor.java", "record Valor(int a) {}", 1000)
        self.criar(f"backend/core-api/{PACOTE}/domain/Marca.java", "@interface Marca {}", 1000)
        self.criar("backend/core-api/target/surefire-reports/a.xml", "", 2000)
        motivo = self.rodar("stop", {})["reason"]
        self.assertIn("o lugar é domain/model", motivo)
        self.assertIn("Marca.java: papel da classe não reconhecido", motivo)

    def test_texto_com_barra_e_asterisco_nao_esconde_codigo(self):
        codigo = 'class X { String a = "/api/**"; double valorBruto; /* fim */ }'
        self.assertTrue(self.pre(f"backend/core-api/{J}", codigo))

    def test_session(self):
        self.assertIsNone(self.rodar("session", {}))
        self.criar("specs/001-fluxo-caixa-diario/tasks.md", "- [x] T001 A\n- [ ] T002 B\n")
        texto = self.rodar("session", {})["hookSpecificOutput"]["additionalContext"]
        self.assertIn("1/2", texto)
        self.assertIn("T002 B", texto)


if __name__ == "__main__":
    unittest.main()
