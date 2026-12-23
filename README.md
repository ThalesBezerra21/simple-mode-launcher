# Modo Simples — launcher Android estilo "Acesso Assistido"

Tela inicial com poucos apps grandes, escolhidos por você. Para sair, toque e segure o
cadeado 🔒 no canto e digite o PIN. Assim você volta ao celular normal.

## Telas

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home-medio.png" width="200"><br>Tela simples: ícones médios</td>
    <td align="center"><img src="docs/screenshots/home-pequeno.png" width="200"><br>Ícones pequenos, estilo vidro</td>
    <td align="center"><img src="docs/screenshots/home-grande.png" width="200"><br>Ícones grandes em lista, estilo escuro</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/configuracoes.png" width="200"><br>Configurações com o resumo do dia</td>
    <td align="center"><img src="docs/screenshots/aparencia.png" width="200"><br>Aparência com prévia</td>
    <td align="center"><img src="docs/screenshots/apps.png" width="200"><br>Escolha dos apps</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/pin.png" width="200"><br>PIN para sair do modo simples</td>
    <td></td>
    <td></td>
  </tr>
</table>

Os apps mostrados nas imagens são exemplos.

## APK pronto

Na pasta [`apk/`](apk/) há dois APKs já compilados:

- [`modo-simples-release.apk`](apk/modo-simples-release.apk): versão de produção, assinada com a chave de release (use esta).
- [`modo-simples-debug.apk`](apk/modo-simples-debug.apk): versão de debug.

Instale com `adb install -r apk/modo-simples-release.apk` ou copie para o celular e abra
(é preciso permitir "instalar apps desconhecidos"). As duas versões têm assinaturas diferentes:
para trocar de uma para a outra, desinstale a anterior antes.

## Compilar e instalar

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Na primeira abertura o app pede um PIN e mostra as configurações. Depois:

1. **Apps do modo simples**: marque os apps que vão aparecer.
2. **Launcher do modo normal**: escolha o launcher original (ex.: Pixel Launcher, One UI Home).
3. **Definir como launcher padrão**: escolha "Modo Simples" como app de tela inicial.
4. **Ativar modo simples agora**.

Em **Aparência** você escolhe o fundo (fundos prontos ou uma foto), o tamanho dos ícones
(pequeno com 3 por linha, médio com 2, ou grande em lista), o estilo dos blocos (cores do app,
vidro, escuro ou nenhum, só o ícone sem o quadrado), se os nomes dos apps aparecem
e a ordem dos apps. Uma prévia mostra o resultado na hora. A foto pode ser
escolhida mesmo com o modo simples e o bloqueio total ativos.

Os apps ficam em páginas: quando não cabem na tela, deslize para o lado (as bolinhas embaixo
mostram a página). Tocar e segurar um app abre um menu com **Abrir**, **Informações do app**,
**Desinstalar** (só para apps que não vieram de fábrica) e **Remover da tela simples**; no modo
simples, as opções marcadas com 🔒 pedem o PIN.

A engrenagem ⚙ na tela simples abre as configurações. Com o modo simples ativo, a aparência
pode ser mudada livremente; as mudanças importantes (apps mostrados, launcher do modo normal,
PIN, volta automática, sair do modo simples) pedem o PIN e aparecem marcadas com 🔒.

No topo das configurações fica o resumo do dia: quantas vezes o modo simples foi desativado
e o tempo de uso em cada modo, contando só a tela ligada e desbloqueada. Esse tempo vem dos
eventos de uso do Android (os mesmos do Bem-estar digital), então é preciso permitir uma vez o
"acesso aos dados de uso" pelo botão que aparece no resumo (Android 9 ou mais recente).

No modo normal fica uma notificação "Toque para voltar ao modo simples", e o app
também volta sozinho ao modo simples quando a tela desliga (dá para desligar isso nas configurações).
Sem um launcher escolhido para o modo normal, o app mostra a lista de todos os apps, com uma
barra de pesquisa no topo (ignora acentos; "Ir" no teclado abre o primeiro resultado).
O ícone "Modo Simples" na gaveta abre as configurações.

> **Atenção ao atualizar:** reinstalar ou atualizar o app faz o Android voltar ao launcher
> anterior. Sem o bloqueio total, defina o Modo Simples como launcher padrão de novo depois
> de atualizar. Com o bloqueio total ativo, o app faz isso sozinho.

## Bloqueio total (recomendado)

Sem isso, alguém pode sair do modo simples pela barra de notificações ou pelos apps recentes.
Com o app como *Device Owner*, ele usa o Lock Task Mode do Android: barra de notificações,
recentes e troca de launcher ficam bloqueados, e só os apps escolhidos (e o discador) abrem.

```bash
adb shell dpm set-device-owner com.modosimples.launcher/.AdminReceiver
```

Antes, remova as contas do aparelho (Configurações → Contas) e adicione-as de novo depois.
O Android só aceita esse comando quando o aparelho não tem contas.
Para desinstalar o app depois, use **Desativar bloqueio total** nas configurações.

## Proteção dos apps recentes (sem bloqueio total)

A tela de apps recentes é desenhada pelo launcher do sistema (Pixel Launcher, One UI…), não
por este app. Por isso ela mostra o papel de parede do sistema e permite abrir os apps usados
recentemente. Um launcher comum não consegue trocar essa tela.

Quando o bloqueio total não é possível, ative em **Configurações → Acessibilidade** o serviço
**Modo Simples: proteção** (há um botão nas configurações do app). Com o modo simples ativo,
ele fecha na hora a tela de recentes e qualquer app que não esteja na tela simples, voltando
ao início. Ficam liberados a barra de status, o discador, o teclado, os pedidos de permissão e as
telas do sistema abertas pelo próprio app (seletor de foto, desinstalar, informações do app).
O serviço não lê o conteúdo da tela, só o nome do app que apareceu. No Android 13 ou mais recente,
se a opção estiver cinza, abra **Informações do app → ⋮ → Permitir configurações restritas**.

## Estrutura

| Arquivo | Função |
|---|---|
| `HomeActivity.kt` | Tela inicial: grade simples ou encaminhamento ao modo normal |
| `PinActivity.kt` | Teclado de PIN (criar/verificar). Depois de 5 erros, espera cada vez maior |
| `AdminActivity.kt` | Configurações |
| `AppPickerActivity.kt` | Escolha dos apps |
| `AppearanceActivity.kt` | Fundo, tamanho e estilo, com prévia |
| `OrderActivity.kt` | Ordem dos apps |
| `SimpleScreenView.kt` | A tela simples (usada na tela inicial e na prévia) |
| `Pager.kt` | Páginas horizontais da tela inicial (deslizar para o lado) |
| `Look.kt` | Fundos, cor de cada app e desenho dos blocos |
| `Kiosk.kt` | Lock Task Mode (bloqueio total) |
| `GuardService.kt` | Proteção por acessibilidade: fecha recentes e apps não permitidos no modo simples |
| `NormalModeService.kt` | Notificação e volta automática ao modo simples quando a tela desliga |
| `Stats.kt` | Estatísticas do dia (saídas e tempo em cada modo) |
| `UpdateReceiver.kt` | Após atualizar o app, restaura a tela inicial (com bloqueio total) |
| `Prefs.kt` | Preferências; PIN guardado como hash PBKDF2 com salt |
