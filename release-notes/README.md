# Notas da versão

Um arquivo por versão: `X.Y.Z.md`, com o mesmo número do `versionName` em
`app/build.gradle.kts`. Quem aumenta a versão cria o arquivo no mesmo commit; o build
(`./gradlew assembleDebug`, task `checkReleaseNotes`) falha se o arquivo da versão atual não
existir ou estiver fora do formato. Veja a seção *Release notes* do [CONTRIBUTING](../CONTRIBUTING.md).

Copie este modelo:

```markdown
## O que mudou

<!-- Explicação didática para quem não acompanhou o desenvolvimento: o que mudou, por que,
     e o que a pessoa vai notar ao usar ("antes… agora…"). Apague as subseções que não usar. -->

### Novidades

- 

### Correções

- 

### Outras mudanças

- 

## Resumo no app

<!-- Frases curtas e simples, sem termos técnicos: aparece no app, na tela de nova versão. -->

### pt

- 

### en

- 
```

- **O que mudou** vai para a página da release no GitHub, antes da lista de PRs gerada por ele.
- **Resumo no app** é o que o app mostra ao tocar em *Nova versão disponível*. Até 700
  caracteres por língua. Os blocos `### pt`, `### en`, `### es`… são opcionais: o app mostra o da
  língua do aparelho, senão o de inglês, senão o primeiro. Sem blocos, o mesmo texto vale para todas.
- Comentários HTML (`<!-- -->`) são ignorados.
