#!/usr/bin/env python3
"""Hooks do projeto. Uso: guardas.py pre|stop|session (JSON do evento em stdin).

pre     - bloqueia escrita que viole a constituição ou ponha a classe no subpacote errado
stop    - ao encerrar, revisa o código e cobra testes e swagger.yaml, uma vez por estado
session - informa o andamento das tarefas
Erro interno nunca bloqueia o trabalho: é informado e o fluxo segue.
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

RAIZ = Path(os.environ.get("CLAUDE_PROJECT_DIR") or Path(__file__).resolve().parents[2]).resolve()
ESCRITA = ("core-api", "producer-outbox-relay")
LEITURA = ("consumer-consolidation-data", "reports-api")
APIS = ("core-api", "reports-api")
TAREFAS = "specs/001-fluxo-caixa-diario/tasks.md"

MONGO = re.compile(r"org\.springframework\.data\.mongodb|com\.mongodb|starter-data-mongodb|mongodb-driver")
POSTGRES = re.compile(
    r"jakarta\.persistence|org\.springframework\.(?:data\.jpa|jdbc)|org\.postgresql|java\.sql\."
    r"|starter-(?:data-jpa|jdbc|flyway)|<artifactId>(?:postgresql|flyway-[\w-]+)<")
DINHEIRO = r"\w*(?:valor|saldo|amount|balance|totalentradas|totalsaidas)\w*"
FLUTUANTE = re.compile(
    rf"\b(?:double|float)\s+{DINHEIRO}|{DINHEIRO}(?:\(\))?\.(?:double|float)Value\(|FieldType\.DOUBLE", re.I)
APAGA = re.compile(r"\b(?:DELETE\s+FROM|TRUNCATE(?:\s+TABLE)?)\s+(?:\w+\.)?lancamento_caixa\b", re.I)
LOG = re.compile(r"\blog(?:ger)?\.(?:trace|debug|info|warn|error)\((.*)", re.I)
SENSIVEL = re.compile(r"\b(?:get)?(?:valor|saldo|descricao|payload|requestBody|amount)\b", re.I)
SEGREDO = re.compile(r"-----BEGIN (?:[A-Z]+ )*PRIVATE KEY-----|\bAKIA[0-9A-Z]{16}\b")


# Numa só passada: assim "/api/**" não abre comentário e // dentro de texto não corta a linha.
LITERAL = re.compile(
    r'"""(?:\\.|[^\\])*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'|/\*.*?\*/|//[^\n]*', re.S)

# Subpacotes por papel da classe (specs/003-subpacotes-por-papel, FR-002).
FONTE = re.compile(r"backend/[^/]+/src/main/java/br/com/fluxocaixa/[^/]+/(?:(.+)/)?([^/]+)\.java")
DADO_ANOTADO = re.compile(r"@(?:Entity|Embeddable|MappedSuperclass|Document|ConfigurationProperties)\b")
DADO_NOME = re.compile(r"(?:Request|Response|Dto|DTO|VO|Entity)$")
INTERNO = re.compile(r"^[ \t]+((?:\w+[ \t]+)*?)(?:record|enum)[ \t]+(\w+)\s*(?:<[^{(]*>)?\s*[({]|"
                     r"^[ \t]+((?:\w+[ \t]+)*?)enum[ \t]+(\w+)\s+implements\b", re.M)
SUBPACOTES = {
    "api": {"dado": "dto", "controller": "controllers", "logica": "support"},
    "application": {"dado": "dto", "logica": "usecases"},
    "domain": {"dado": "model", "logica": "services"},
    "acesso": {"dado": "entities", "repositorio": "repositories", "logica": "config"},
    "infrastructure": {"dado": "model"},
}


def sem_literais(texto):
    return LITERAL.sub(lambda m: '""' if m[0][0] in "\"'" else " ", texto)


def papel(nome, codigo):
    """dado, excecao, controller, repositorio, principal ou logica; None se o tipo não for reconhecido."""
    m = re.search(rf"\b(record|enum|class|interface)\s+{re.escape(nome)}\b([^{{]*)", codigo)
    if not m or codigo[:m.start(1)].rstrip().endswith("@"):
        return None
    antes, tipo, resto = codigo[:m.start(1)], m[1], m[2]
    if "@SpringBootApplication" in antes:
        return "principal"
    if tipo == "class" and (nome.endswith("Exception") or re.search(r"\bextends\s+\w*Exception\b", resto)):
        return "excecao"
    if tipo in ("record", "enum") or DADO_ANOTADO.search(antes) or (tipo == "class" and DADO_NOME.search(nome)):
        return "dado"
    if re.search(r"@(?:Rest)?Controller\b", antes):
        return "controller"
    if nome.endswith("Repository") or re.search(r"@Repository\b", antes):
        return "repositorio"
    return "logica"


def destino(pacote, tipo):
    """Pacote onde a classe deve estar, a partir do atual; None se qualquer lugar da camada servir."""
    partes = pacote.split("/")
    camada, base = partes[0], partes[0]
    if camada == "infrastructure" and len(partes) > 1:
        base = "/".join(partes[:2])
        if partes[1] in ("persistence", "mongo"):
            camada = "acesso"
        elif partes[1] in ("model", "exceptions"):
            base = camada
    if tipo == "excecao":
        return f"{base}/exceptions"
    mapa = SUBPACOTES[camada]
    sub = mapa.get(tipo) or mapa.get("dado" if tipo == "dado" else "logica")
    return f"{base}/{sub}" if sub else None


def fora_do_lugar(rel, texto):
    """Violações de subpacote. Precisa do conteúdo completo do arquivo."""
    m = FONTE.fullmatch(rel)
    if not m or m[2] in ("package-info", "module-info"):
        return []
    pacote, nome = m[1] or "", m[2]
    codigo = sem_literais(texto)
    tipo = papel(nome, codigo)
    if tipo is None or tipo == "principal":
        return []
    camada = pacote.split("/")[0]
    if camada not in SUBPACOTES or camada == "acesso":
        # Na raiz ficam só a classe principal e os módulos que são apenas dados, como event-contracts.
        return [] if tipo == "dado" else [
            f"{nome} está fora das camadas; mova para api, application, domain ou infrastructure."]
    achados = []
    certo = destino(pacote, tipo)
    if certo and not f"{pacote}/".startswith(f"{certo}/"):
        o_que = {"dado": "classe de dados", "excecao": "exceção", "repositorio": "repositório"}.get(tipo, tipo)
        achados.append(f"{nome} é {o_que.replace('logica', 'classe de lógica')}; o lugar é {certo}.")
    elif not certo and re.search(r"(?:^|/)(?:model|exceptions)(?:/|$)", pacote):
        achados.append(f"{nome} é classe de lógica; o lugar é {re.split(r'/(?:model|exceptions)', pacote)[0]}.")
    if tipo not in ("dado", "excecao"):
        for i in INTERNO.finditer(codigo):
            if "private" not in (i[1] or i[3] or ""):
                achados.append(f"{i[2] or i[4]} é dado declarado dentro de {nome}; crie a classe em "
                               f"{destino(pacote, 'dado')} ou torne-o private.")
    return achados


def sem_papel(rel, texto):
    m = FONTE.fullmatch(rel)
    return bool(m) and m[2] not in ("package-info", "module-info") and papel(m[2], sem_literais(texto)) is None


def conteudo_final(rel, entrada):
    """O arquivo como ficará: na edição, o trecho sozinho não mostra o papel da classe."""
    if "content" in entrada:
        return entrada["content"] or ""
    arq = RAIZ / rel
    atual = arq.read_text(encoding="utf-8", errors="ignore") if arq.is_file() else ""
    vezes = -1 if entrada.get("replace_all") else 1
    return atual.replace(entrada.get("old_string") or "", entrada.get("new_string") or "", vezes)


def violacoes(rel, texto):
    """Regras de conteúdo. `rel` é o caminho relativo à raiz, com barras normais."""
    achados = []
    if SEGREDO.search(texto):
        achados.append("contém chave privada ou credencial AWS (Princípio VI).")
    partes = rel.split("/")
    if partes[0] != "backend" or len(partes) < 3 or "/src/test/" in rel:
        return achados
    modulo = partes[1]
    if rel.endswith((".java", "pom.xml")):
        if modulo in ESCRITA and MONGO.search(texto):
            achados.append(f"{modulo} é do lado de escrita e não pode acessar o MongoDB (Princípio III).")
        if modulo in LEITURA and POSTGRES.search(texto):
            achados.append(f"{modulo} é do lado de leitura e não pode acessar o PostgreSQL (Princípio III).")
    if rel.endswith(".java"):
        codigo = sem_literais(texto)
        if FLUTUANTE.search(codigo):
            achados.append("dinheiro em ponto flutuante; use BigDecimal e Decimal128 (Princípio IV).")
        if any(SENSIVEL.search(m.group(1)) for m in LOG.finditer(codigo)):
            achados.append("log com valor, descrição ou corpo da requisição (Princípio VI, D15).")
    if rel.endswith((".java", ".sql")) and APAGA.search(texto):
        achados.append("apaga lancamento_caixa; correções são feitas por estorno (Princípio I).")
    return achados


def versionado(rel):
    r = subprocess.run(["git", "cat-file", "-e", f"HEAD:{rel}"], cwd=RAIZ, capture_output=True)
    return r.returncode == 0


def arquivo_protegido(rel):
    nome = rel.rsplit("/", 1)[-1]
    if re.fullmatch(r"docs/openapi/[^/]+/swagger\.yaml", rel):
        return "é gerado. Altere as anotações e rode: mvn -f backend/pom.xml verify -Popenapi (Princípio VII)."
    if "/db/migration/" in rel and re.match(r"V\d", nome) and versionado(rel):
        return "é uma migration já versionada; alterá-la quebra o Flyway. Crie uma nova versão."
    if (nome.startswith(".env") and not nome.endswith(".example")) or nome.endswith((".pem", ".key", ".p12", ".jks")):
        return "guarda segredo. Use um arquivo .example ou o script de certificados (Princípio VI)."
    return None


def relativo(caminho):
    p = Path(caminho)
    p = p if p.is_absolute() else RAIZ / p
    try:
        return p.resolve().relative_to(RAIZ).as_posix()
    except ValueError:
        return None


def pre(ev):
    entrada = ev.get("tool_input") or {}
    rel = relativo(entrada.get("file_path") or "")
    if not rel or rel.startswith(".claude/hooks/"):
        return None
    protegido = arquivo_protegido(rel)
    motivos = [protegido] if protegido else violacoes(rel, entrada.get("content") or entrada.get("new_string") or "")
    if not protegido:
        motivos += fora_do_lugar(rel, conteudo_final(rel, entrada))
    if not motivos:
        return None
    return {"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "deny",
                                   "permissionDecisionReason": f"{rel}: " + " ".join(motivos)}}


def fontes(base, *extensoes):
    ignorar = {"node_modules", "target", "dist", ".git"}
    for pasta, dirs, nomes in os.walk(base):
        dirs[:] = [d for d in dirs if d not in ignorar]
        for nome in nomes:
            if nome.endswith(extensoes):
                yield Path(pasta) / nome


def mais_recente(arquivos):
    return max((a.stat().st_mtime for a in arquivos), default=0)


def pendencias():
    lista = []
    backend = RAIZ / "backend"
    for arq in fontes(backend, ".java", ".sql", "pom.xml"):
        rel = arq.relative_to(RAIZ).as_posix()
        texto = arq.read_text(encoding="utf-8", errors="ignore")
        lista += [f"{rel}: {v}" for v in violacoes(rel, texto) + fora_do_lugar(rel, texto)]
        if sem_papel(rel, texto):
            lista.append(f"{rel}: papel da classe não reconhecido; confira o subpacote (CLAUDE.md).")
    for modulo in ("event-contracts",) + ESCRITA + LEITURA:
        codigo = mais_recente(fontes(backend / modulo / "src", ".java", ".sql", ".yml"))
        alvo = backend / modulo / "target"
        testes = mais_recente(a for d in ("surefire-reports", "failsafe-reports") for a in fontes(alvo / d, ".xml"))
        if codigo > testes:
            lista.append(f"backend/{modulo}: código alterado depois da última execução dos testes (Princípio V).")
    for modulo in APIS:
        api = mais_recente(a for a in fontes(backend / modulo / "src/main", ".java") if "/api/" in a.as_posix())
        contrato = RAIZ / "docs/openapi" / modulo / "swagger.yaml"
        if api > (contrato.stat().st_mtime if contrato.exists() else 0):
            lista.append(f"docs/openapi/{modulo}/swagger.yaml: desatualizado em relação à API (Princípio VII).")
    return lista


def stop(ev):
    if ev.get("stop_hook_active"):
        return None
    lista = pendencias()
    chave = hashlib.sha256(str(RAIZ).encode()).hexdigest()[:16]
    memoria = Path(tempfile.gettempdir()) / f"fluxo-caixa-guardas-{chave}"
    if not lista:
        memoria.unlink(missing_ok=True)
        return None
    estado = "\n".join(sorted(lista))
    if memoria.exists() and memoria.read_text(encoding="utf-8") == estado:
        return None  # já avisado; não repetir enquanto nada mudar
    memoria.write_text(estado, encoding="utf-8")
    return {"decision": "block", "reason": "Pendências antes de concluir:\n- " + "\n- ".join(lista[:15]) +
            "\nResolva-as ou, se o trabalho ainda estiver em andamento, diga ao usuário o que falta."}


def session(_):
    arq = RAIZ / TAREFAS
    if not arq.exists():
        return None
    linhas = re.findall(r"^- \[([ xX])\] (T\d+.*)$", arq.read_text(encoding="utf-8"), re.M)
    abertas = [t for m, t in linhas if m == " "]
    texto = f"Tarefas: {len(linhas) - len(abertas)}/{len(linhas)} concluídas ({TAREFAS})."
    if abertas:
        texto += f" Próxima: {abertas[0]}"
    return {"hookSpecificOutput": {"hookEventName": "SessionStart", "additionalContext": texto}}


def main():
    try:
        saida = {"pre": pre, "stop": stop, "session": session}[sys.argv[1]](json.load(sys.stdin))
    except Exception as erro:  # noqa: BLE001 - um defeito aqui não pode travar o desenvolvimento
        saida = {"systemMessage": f"guardas.py falhou e não verificou nada: {erro!r}"}
    if saida:
        print(json.dumps(saida, ensure_ascii=False))


if __name__ == "__main__":
    main()
