#!/usr/bin/env python3
"""Static checks for the repository's writing conventions.

Everything a contributor writes in English (code comments, function and type names, the docs,
commit messages, PR titles and descriptions) must be in English, and commit messages and PR
titles must follow Conventional Commits (https://www.conventionalcommits.org). A PR that changes
what the app does (`feat`, `fix`) must also change its tests, or say why not.

The English check is a heuristic tuned to catch Portuguese, the language most likely to slip in:
it counts Portuguese function words, accented letters and common words, and flags text where
they win over English. Text it gets wrong can be skipped with the marker `lang-ignore` on the
same line.

Usage:
  conventions.py lang [--all | --staged | --diff BASE]   English in comments, names and docs
  conventions.py commit-msg FILE [--local]               one commit message (git commit-msg hook)
  conventions.py commits BASE HEAD                       every non-merge commit in BASE..HEAD
  conventions.py pr                                      PR title and body from $PR_TITLE / $PR_BODY
  conventions.py sections                                sections of the PR template in $PR_BODY
  conventions.py tests BASE                              app tests for that PR's lines since BASE

`lang` with no option is the same as `--all`. `--diff BASE` only reports lines added since the
merge base with BASE, and `--staged` only lines in the index, so old text doesn't block new work.
Uses only the standard library (Python 3.8+).
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
IN_CI = os.environ.get("GITHUB_ACTIONS") == "true"

# --------------------------------------------------------------------------------------------
# Language heuristic
# --------------------------------------------------------------------------------------------

# Portuguese words that are not English words (ambiguous ones like "a", "do", "no", "os" left out).
PT_FUNCTION_WORDS = set("""
    de da das dos que não nao para pra com uma umas uns em na nas nos num numa pelo pela pelos
    pelas ao aos às se é são está estão isso isto este esta estes estas esse essa esses essas
    aquele aquela quando também já só mais mas porque porquê como onde sem sobre até depois
    antes ainda cada tudo todo toda todos todas outro outra outros outras pode podem deve devem
    fica ficam vez vezes aqui ali seu sua seus suas ele ela eles elas foi ser ter tem têm faz
    fazer quem qual quais entre então nem muito muita pouco mesmo mesma lá agora sempre nunca
    enquanto porém senão caso vai vão há ou seja após desde durante existe existem partir
    maior menor melhor pior aqui dentro fora
""".split())

# Common Portuguese content words in this kind of code base, for short comments and identifiers.
PT_CONTENT_WORDS = set("""
    tela telas botão botao botões botoes cor cores fundo fundos texto textos tema temas fonte
    fontes ícone icone ícones icones aberto aberta fechado fechada foto fotos preto branco
    teclado página pagina páginas chave senha usuário usuario configurações configuracoes
    versão versao arquivo arquivos pasta lista grade toque dedo cadeado bloqueio bloqueado
    bloquear desbloquear abrir fechar salvar carregar mostrar esconder mudar trocar apagar
    criar ler escrever baixar instalar atualizar atualização checar conferir pegar guardar
    usar escolher escolhido escolhidos aparência aparencia modo simples padrão padrao nova
    novo novas novos primeiro primeira última ultima último ultimo próximo proxima próxima
    anterior atual cada lado cima baixo esquerda direita largura altura tamanho rápido rapido
    lento devagar sorteio sorteado sorteados dia dias hora horas semana erro erros aviso avisos
    notas nota resumo idioma idiomas língua lingua línguas linguas tradução traducao traduções
    nome nomes número numero quantidade mensagem mensagens janela janelas barra barras sistema
    tempo uso pesquisa busca limpa limpar esconde mostra abre fecha salva carrega muda troca
    esperado esperando longo curto quebra quebrar vazio vazia cheio cheia ver chame chamar cuida
    resto leve tocar segundo plano voltando desligar ligar fixo derivado trava gravar disco
    lugar antigo antiga chamadas recebidas componente aceita pacote classe
""".split())

# Short words that are Portuguese articles or prepositions but also English ("a", "do", "no"...).
# They only count when nothing in the text is clearly English.
PT_WEAK_WORDS = {"a", "o", "e", "as", "os", "do", "no", "um"}

EN_FUNCTION_WORDS = set("""
    the of and to in is it that for with on as are this be or by from an not when if so we you
    which only but at was has have its can into after before each all there their then than
    these those what while would should could will does don't doesn't isn't it's they them our
    your any some no yes how why where who also just more most other such same both either
""".split())

# Accented letters common in Portuguese (also in some English loanwords, hence `lang-ignore`).
PT_LETTERS = re.compile(r"[ãõçâêôáéíóúàÃÕÇÂÊÔÁÉÍÓÚÀ]")
WORD = re.compile(r"[^\W\d_]+(?:['’][^\W\d_]+)?")
# URLs and dotted names (com.android.settings, build.gradle.kts), whose parts aren't prose.
URL = re.compile(r"(?:https?://|www\.)\S+|\b\w+(?:\.\w+)+\b")
IGNORE_MARKER = "lang-ignore"


def portuguese_words(text: str) -> list[str] | None:
    """Returns the Portuguese words that make `text` look Portuguese, or None if it looks fine."""
    if IGNORE_MARKER in text:
        return None
    words = [w.lower() for w in WORD.findall(URL.sub(" ", text))]
    if not words:
        return None
    pt = [w for w in words if w in PT_FUNCTION_WORDS or w in PT_CONTENT_WORDS or PT_LETTERS.search(w)]
    en = [w for w in words if w in EN_FUNCTION_WORDS]
    if not pt:
        return None
    weak = [w for w in words if w in PT_WEAK_WORDS]
    accented = [w for w in pt if PT_LETTERS.search(w)]
    # Two Portuguese signals that beat the English ones or, with no English word at all, a text
    # that is a quarter Portuguese, has Portuguese accents or Portuguese articles.
    if (len(pt) >= 2 and len(pt) > len(en)) or (not en and (len(pt) / len(words) >= 0.25 or weak or accented)):
        return sorted(set(pt), key=pt.index)
    return None


def identifier_words(name: str) -> str:
    """`loadIconsNow` / `KEY_APP_FONT` → "load icons now" / "key app font"."""
    name = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", name)
    name = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1 \2", name)
    return name.replace("_", " ").lower()


def identifier_is_portuguese(name: str) -> list[str] | None:
    words = identifier_words(name).split()
    pt = [w for w in words if w in PT_CONTENT_WORDS or w in PT_FUNCTION_WORDS or PT_LETTERS.search(w)]
    return pt or None


# --------------------------------------------------------------------------------------------
# Extracting what to check from each kind of file
# --------------------------------------------------------------------------------------------

# Each extractor yields (line number, kind, text).

def c_like_comments(source: str):
    """Comments of Kotlin / Gradle Kotlin DSL, skipping string and char literals."""
    i, line, n = 0, 1, len(source)
    while i < n:
        c = source[i]
        if c == "\n":
            line += 1
            i += 1
        elif source.startswith("//", i):
            end = source.find("\n", i)
            end = n if end < 0 else end
            yield line, "comment", source[i + 2:end]
            i = end
        elif source.startswith("/*", i):
            end = source.find("*/", i + 2)
            end = n if end < 0 else end
            for k, text in enumerate(source[i + 2:end].split("\n")):
                yield line + k, "comment", re.sub(r"^\s*\*", "", text)
            line += source.count("\n", i, end)
            i = end + 2
        elif source.startswith('"""', i):
            end = source.find('"""', i + 3)
            end = n if end < 0 else end
            line += source.count("\n", i, end)
            i = end + 3
        elif c == '"' or c == "'":
            j = i + 1
            while j < n and source[j] != c and source[j] != "\n":
                j += 2 if source[j] == "\\" else 1
            i = j + 1
        else:
            i += 1


DECLARATION = re.compile(
    r"\b(fun|class|interface|object)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(`[^`]+`|[^\W\d]\w*)"
)
KIND_NAMES = {"fun": "function name", "class": "class name", "interface": "interface name", "object": "object name"}


def kotlin_names(source: str):
    # Blank out comments and strings so their words don't look like declarations.
    blanked = re.sub(r"//[^\n]*|/\*.*?\*/|\"(?:\\.|[^\"\\\n])*\"", lambda m: re.sub(r"[^\n]", " ", m.group()), source, flags=re.S)
    for lineno, text in enumerate(blanked.split("\n"), 1):
        for m in DECLARATION.finditer(text):
            yield lineno, KIND_NAMES[m.group(1)], m.group(2).strip("`")


HASH_COMMENT = re.compile(r"(?:^|\s)#(?!!)(.*)$")
QUOTED = re.compile(r"\"(?:\\.|[^\"\\])*\"|'[^'\n]*'")


def hash_comments(source: str):
    """`#` comments of YAML, shell, Python, .properties and .gitignore files."""
    for lineno, text in enumerate(source.split("\n"), 1):
        m = HASH_COMMENT.search(QUOTED.sub('""', text))
        if m:
            yield lineno, "comment", m.group(1)


def xml_comments(source: str):
    for m in re.finditer(r"<!--(.*?)-->", source, flags=re.S):
        start = source.count("\n", 0, m.start()) + 1
        for k, text in enumerate(m.group(1).split("\n")):
            yield start + k, "comment", text


INLINE_CODE = re.compile(r"`[^`]*`")
MD_LINK_TARGET = re.compile(r"\]\([^)]*\)")
HTML_TAG = re.compile(r"</?[a-zA-Z][^>]*>")


def markdown_prose(source: str, stop_at: str | None = None):
    """Prose lines of a Markdown file, without fenced code, inline code, links and tags."""
    fence = None
    for lineno, text in enumerate(source.split("\n"), 1):
        if stop_at and text.strip() == stop_at:
            return
        stripped = text.lstrip()
        if stripped.startswith(("```", "~~~")):
            marker = stripped[:3]
            fence = None if fence == marker else (fence or marker)
            continue
        if fence:
            continue
        text = HTML_TAG.sub(" ", MD_LINK_TARGET.sub("]", INLINE_CODE.sub(" ", text)))
        text = text.replace("<!--", " ").replace("-->", " ")
        yield lineno, "text", text


MARKDOWN_FILES = {"README.md", "AGENTS.md", "CONTRIBUTING.md", "CLAUDE.md"}
HASH_FILES = {".gitignore", ".gitattributes"}
HASH_SUFFIXES = {".yml", ".yaml", ".sh", ".py", ".properties", ".toml"}
TRANSLATION_DIR = re.compile(r"(^|/)res/values-[^/]+/")
RELEASE_NOTES = re.compile(r"^release-notes/\d+\.\d+\.\d+\.md$")


def items_for(path: str, source: str):
    """What to check in `path`: (line, kind, text) for prose and ("name", line, kind, name)."""
    name = Path(path).name
    suffix = Path(path).suffix
    if suffix in {".kt", ".kts", ".java"}:
        yield from c_like_comments(source)
        for lineno, kind, ident in kotlin_names(source):
            yield lineno, kind, ("name", ident)
    elif suffix == ".xml":
        if not TRANSLATION_DIR.search(path):  # comments in translations may use their language
            yield from xml_comments(source)
    elif suffix in HASH_SUFFIXES or name in HASH_FILES or path.startswith(".githooks/"):
        yield from hash_comments(source)
    elif RELEASE_NOTES.match(path):
        # Only "What's new" is English; the in-app summary has a block per app language.
        yield from markdown_prose(source, stop_at="## In-app summary")
    elif suffix == ".md" and (name in MARKDOWN_FILES or path.startswith((".github/", "release-notes/", "docs/"))):
        yield from markdown_prose(source)


def check_file(path: str, only_lines: set[int] | None) -> list[str]:
    try:
        source = (ROOT / path).read_text(encoding="utf-8")
    except (UnicodeDecodeError, FileNotFoundError, IsADirectoryError):
        return []
    errors = []
    for lineno, kind, text in items_for(path, source):
        if only_lines is not None and lineno not in only_lines:
            continue
        if isinstance(text, tuple):
            line_text = source.split("\n")[lineno - 1]
            words = None if IGNORE_MARKER in line_text else identifier_is_portuguese(text[1])
            what = f"{kind} `{text[1]}`"
        else:
            words = portuguese_words(text)
            what = f"{kind} \"{text.strip()[:80]}\""
        if words:
            errors.append(report(path, lineno, f"{what} is not in English (looks Portuguese: {', '.join(words[:5])})"))
    return errors


# --------------------------------------------------------------------------------------------
# Git helpers
# --------------------------------------------------------------------------------------------

def git(*args: str) -> str:
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def added_lines(diff_args: list[str]) -> dict[str, set[int]]:
    """Lines added per file, from `git diff -U0`."""
    out = git("diff", "-U0", "--no-color", "--no-ext-diff", "--diff-filter=AMR", *diff_args)
    result: dict[str, set[int]] = {}
    current = None
    for line in out.split("\n"):
        if line.startswith("+++ "):
            current = line[6:] if line.startswith("+++ b/") else None
            if current:
                result.setdefault(current, set())
        elif line.startswith("@@") and current:
            m = re.search(r"\+(\d+)(?:,(\d+))?", line)
            start, count = int(m.group(1)), int(m.group(2) or 1)
            result[current].update(range(start, start + count))
    return result


def report(path: str | None, line: int | None, message: str) -> str:
    if IN_CI:
        location = f" file={path},line={line}" if path else ""
        print(f"::error{location}::{message}")
    return f"{path}:{line}: {message}" if path else message


# --------------------------------------------------------------------------------------------
# Commit messages and PRs
# --------------------------------------------------------------------------------------------

TYPES = ("feat", "fix", "docs", "style", "refactor", "perf", "test", "build", "ci", "chore", "revert")
HEADER = re.compile(rf"^(?:{'|'.join(TYPES)})(?:\([a-z0-9][a-z0-9._/-]*\))?!?: \S")
MAX_HEADER = 72
GIT_GENERATED = re.compile(r"^(Merge (branch|pull request|remote-tracking branch|tag) |Revert \")")
AUTOSQUASH = re.compile(r"^(fixup|squash|amend)! ")
TRAILER = re.compile(r"^[A-Za-z][\w-]*: .*$|^[A-Za-z][\w-]* #\d+$")


def clean_message(message: str) -> str:
    """Drops git's comment lines, the scissors and everything after it."""
    lines = []
    for line in message.split("\n"):
        if line.startswith("# ------------------------ >8"):
            break
        if not line.startswith("#"):
            lines.append(line)
    return "\n".join(lines).strip()


def check_title(title: str, what: str) -> list[str]:
    errors = []
    if not HEADER.match(title):
        errors.append(
            f"{what} \"{title}\" doesn't follow Conventional Commits: "
            f"<type>[(scope)][!]: <description>, with type one of {', '.join(TYPES)}. "
            f"Example: \"fix(pin): keep the lockout after a reboot\""
        )
    elif len(title) > MAX_HEADER:
        errors.append(f"{what} \"{title}\" is {len(title)} characters long (at most {MAX_HEADER})")
    words = portuguese_words(title)
    if words:
        errors.append(f"{what} \"{title}\" is not in English (looks Portuguese: {', '.join(words[:5])})")
    return errors


def check_body(body: str, what: str) -> list[str]:
    errors = []
    for lineno, _, text in markdown_prose(body):
        if TRAILER.match(text.strip()):
            continue
        words = portuguese_words(text)
        if words:
            errors.append(f"{what}, line {lineno}: \"{text.strip()[:80]}\" is not in English (looks Portuguese: {', '.join(words[:5])})")
    return errors


def check_message(message: str, what: str, allow_autosquash: bool) -> list[str]:
    message = clean_message(message)
    if not message:
        return []
    header, _, body = message.partition("\n")
    if GIT_GENERATED.match(header) or (allow_autosquash and AUTOSQUASH.match(header)):
        return []
    errors = check_title(header, what)
    if body and not body.startswith("\n"):
        errors.append(f"{what}: leave a blank line between the header and the body")
    return errors + check_body(body, what)


# --------------------------------------------------------------------------------------------
# Tests of a PR
# --------------------------------------------------------------------------------------------

NEEDS_TESTS = re.compile(r"^(?:feat|fix)(?:\([^)]*\))?!?: ")
APP_CODE = re.compile(r"^app/src/main/java/.+\.(?:kt|java)$")
APP_TESTS = re.compile(r"^app/src/test/.+\.(?:kt|java)$")
NO_TESTS = re.compile(r"^[ \t]*No tests:[ \t]*\w+(?:[^\w\n]+\w+){2,}", re.I | re.M)


def without_comments(body: str) -> str:
    return re.sub(r"<!--.*?(?:-->|\Z)", "", body.replace("\r\n", "\n"), flags=re.S)


def sections(body: str) -> dict[str, str]:
    """Text of each `## Heading` of a PR description, by the heading in lower case."""
    parts = re.split(r"^##[ \t]+(.+?)[ \t#]*$", without_comments(body), flags=re.M)
    return {name.lower(): text for name, text in zip(parts[1::2], parts[2::2])}


def missing_sections(body: str, template: str) -> list[str]:
    """Errors of the template sections that `body` doesn't have or leaves empty (a check box isn't an answer)."""
    written = sections(body)
    errors = []
    for name in re.findall(r"^##[ \t]+(.+?)[ \t]*$", without_comments(template), flags=re.M):
        text = written.get(name.lower())
        if text is None:
            problem = "is missing"
        elif not re.search(r"\w", re.sub(r"^\s*[-*] \[[ xX]\].*$|^#+ .*$", "", text, flags=re.M)):
            problem = "is empty"
        else:
            continue
        errors.append(f"PR description: the section \"## {name}\" {problem}. Fill in .github/pull_request_template.md.")
    return errors


def missing_tests(title: str, body: str, changed: list[str], added: list[str]) -> str | None:
    """Error of a PR that needs tests and has none. `added`: changed files that got new lines."""
    if not NEEDS_TESTS.match(title) or not any(APP_CODE.match(f) for f in changed):
        return None
    if any(APP_TESTS.match(f) for f in added):
        return None
    if NO_TESTS.search(without_comments(body)):
        return None
    return (
        "This PR changes what the app does (feat or fix) without adding to its tests in app/src/test. "
        "Add a test that fails without the change or, if none makes sense, a line "
        "\"No tests: <reason>\" (at least three words) to the PR description. See \"Tests\" in CONTRIBUTING.md."
    )


# --------------------------------------------------------------------------------------------
# Commands
# --------------------------------------------------------------------------------------------

def cmd_lang(args: list[str]) -> list[str]:
    if not args or args == ["--all"]:
        files = {path: None for path in git("ls-files").split("\n") if path}
    elif args == ["--staged"]:
        files = added_lines(["--cached"])
    elif len(args) == 2 and args[0] == "--diff":
        files = added_lines([f"{args[1]}...HEAD"])
    else:
        raise SystemExit(__doc__)
    errors = []
    for path, lines in sorted(files.items()):
        errors += check_file(path, lines)
    return errors


def cmd_commit_msg(args: list[str]) -> list[str]:
    if not args:
        raise SystemExit(__doc__)
    message = Path(args[0]).read_text(encoding="utf-8")
    errors = check_message(message, "Commit message", allow_autosquash="--local" in args)
    return [report(None, None, e) for e in errors]


def cmd_commits(args: list[str]) -> list[str]:
    if len(args) != 2:
        raise SystemExit(__doc__)
    errors = []
    for sha in git("rev-list", "--no-merges", "--reverse", f"{args[0]}..{args[1]}").split():
        message = git("log", "-1", "--format=%B", sha)
        errors += check_message(message, f"Commit {sha[:9]}", allow_autosquash=False)
    return [report(None, None, e) for e in errors]


def cmd_pr(args: list[str]) -> list[str]:
    title = os.environ.get("PR_TITLE", "").strip()
    body = os.environ.get("PR_BODY", "") or ""
    errors = check_title(title, "PR title") + check_body(body.replace("\r\n", "\n"), "PR description")
    return [report(None, None, e) for e in errors]


def cmd_sections(args: list[str]) -> list[str]:
    template = (ROOT / ".github/pull_request_template.md").read_text(encoding="utf-8")
    return [report(None, None, e) for e in missing_sections(os.environ.get("PR_BODY", "") or "", template)]


def cmd_tests(args: list[str]) -> list[str]:
    if len(args) != 1:
        raise SystemExit(__doc__)
    since = f"{args[0]}...HEAD"
    changed = git("diff", "--name-only", "--no-renames", since).split("\n")
    added = [path for path, lines in added_lines([since]).items() if lines]
    title = os.environ.get("PR_TITLE", "").strip()
    error = missing_tests(title, os.environ.get("PR_BODY", "") or "", changed, added)
    return [report(None, None, error)] if error else []


COMMANDS = {"lang": cmd_lang, "commit-msg": cmd_commit_msg, "commits": cmd_commits, "pr": cmd_pr,
            "sections": cmd_sections, "tests": cmd_tests}


def main() -> int:
    if len(sys.argv) < 2 or sys.argv[1] not in COMMANDS:
        print(__doc__, file=sys.stderr)
        return 2
    errors = COMMANDS[sys.argv[1]](sys.argv[2:])
    if not IN_CI:
        for error in errors:
            print(error, file=sys.stderr)
    if errors:
        print(f"\n{len(errors)} problem(s). See CONTRIBUTING.md.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
