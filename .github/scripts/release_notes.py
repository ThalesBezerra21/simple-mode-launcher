#!/usr/bin/env python3
"""
Notas da versão escritas na descrição de todo PR para a main (veja CONTRIBUTING.md).

    release_notes.py check <corpo-do-pr.md>   confere o formato (erros no padrão do GitHub Actions)
    release_notes.py build <corpo-do-pr.md>   imprime o texto da release do GitHub

A descrição do PR precisa de duas seções:

    ## O que mudou      explicação didática, para a página da release
    ## Resumo no app    versão curta e simples, mostrada no app na tela de nova versão

O "Resumo no app" pode ter um bloco por língua ("### pt", "### en"...). Na release ele fica
entre os marcadores APP_START e APP_END, que o app procura (Updates.kt). As notas geradas pelo
GitHub (lista de PRs) entram depois, pelo --generate-notes do `gh release create`.
"""
import re
import sys

DETAILS = "o que mudou"
SUMMARY = "resumo no app"
SUMMARY_MAX = 700
APP_START = "<!-- app-summary:start -->"
APP_END = "<!-- app-summary:end -->"
LANG = re.compile(r"^[a-z]{2,3}(-[A-Za-z0-9]{2,4})?$")

TEMPLATE = """\
## O que mudou

Explique para quem não acompanhou o desenvolvimento: o que mudou, por que,
e o que a pessoa vai notar ao usar. Pode separar em ### Novidades / ### Correções.

## Resumo no app

Até 700 caracteres, em linguagem simples (aparece no app, na tela de nova versão).
Opcional: um bloco por língua com ### pt, ### en...

Modelo pronto: .github/PULL_REQUEST_TEMPLATE/release.md"""


def sections(body: str) -> dict[str, str]:
    """Seções de nível 2 (## Título) → conteúdo, sem comentários HTML."""
    body = re.sub(r"<!--.*?-->", "", body.replace("\r\n", "\n"), flags=re.S)
    out: dict[str, list[str]] = {}
    current = None
    for line in body.split("\n"):
        m = re.match(r"^##\s+(.+?)\s*#*\s*$", line)
        if m:
            current = m.group(1).strip().lower()
            out[current] = []
        elif current is not None:
            out[current].append(line)
    return {k: "\n".join(v).strip() for k, v in out.items()}


def meaningful(text: str) -> str:
    """O texto sem títulos e sem itens de lista vazios (o que sobra de um modelo não preenchido)."""
    lines = []
    for line in text.split("\n"):
        s = line.strip()
        if not s or s.startswith("#") or re.fullmatch(r"[-*+]\s*(\[[ x]\])?", s):
            continue
        lines.append(s)
    return " ".join(lines)


def languages(summary: str) -> list[tuple[str | None, str]]:
    """Blocos do resumo: [(língua ou None para o texto antes do primeiro ###, texto)]."""
    blocks: list[tuple[str | None, list[str]]] = [(None, [])]
    for line in summary.split("\n"):
        m = re.match(r"^###\s+(.+?)\s*#*\s*$", line)
        if m:
            blocks.append((m.group(1).strip(), []))
        else:
            blocks[-1][1].append(line)
    return [(lang, "\n".join(lines).strip()) for lang, lines in blocks if lang is not None or "\n".join(lines).strip()]


def problems(body: str) -> list[str]:
    s = sections(body)
    errors = []
    if DETAILS not in s:
        errors.append('Falta a seção "## O que mudou".')
    elif len(meaningful(s[DETAILS])) < 30:
        errors.append('A seção "## O que mudou" está vazia ou curta demais: explique o que mudou nesta versão.')
    if SUMMARY not in s:
        errors.append('Falta a seção "## Resumo no app".')
    else:
        blocks = languages(s[SUMMARY])
        if not blocks:
            errors.append('A seção "## Resumo no app" está vazia.')
        for lang, text in blocks:
            where = f'"## Resumo no app" ({lang})' if lang else '"## Resumo no app"'
            if lang is not None and not LANG.match(lang):
                errors.append(f'{where}: "### {lang}" não é um código de língua (use pt, en, es...).')
            if len(meaningful(text)) < 10:
                errors.append(f"{where} está vazio ou curto demais.")
            if len(text) > SUMMARY_MAX:
                errors.append(f"{where} tem {len(text)} caracteres; o máximo é {SUMMARY_MAX} (ele aparece na tela do celular).")
    return errors


def build(body: str) -> str:
    s = sections(body)
    return f"{APP_START}\n## Resumo\n\n{s[SUMMARY]}\n{APP_END}\n\n## O que mudou\n\n{s[DETAILS]}\n"


def main() -> int:
    if len(sys.argv) != 3 or sys.argv[1] not in ("check", "build"):
        print(__doc__, file=sys.stderr)
        return 2
    with open(sys.argv[2], encoding="utf-8") as f:
        body = f.read()
    errors = problems(body)
    if errors:
        for e in errors:
            print(f"::error::{e}", file=sys.stderr)
        print("\nA descrição de todo PR para a main precisa das notas da versão neste formato:\n", file=sys.stderr)
        print(TEMPLATE, file=sys.stderr)
        return 1
    if sys.argv[1] == "build":
        sys.stdout.write(build(body))
    else:
        print("Notas da versão OK.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
