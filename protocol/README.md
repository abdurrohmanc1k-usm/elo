# Protocolo do CapivaConnect

O CapivaConnect fala o **protocolo KDE Connect versão 8**. Qualquer app CapivaConnect conversa com o KDE Connect
oficial, o GSConnect e o Valent, e o contrário também vale. Tudo o que o KDE Connect não cobre
entra como **extensão**, em pacotes `kdeconnect.elo.*`: o nome segue o padrão
`^kdeconnect(\.[a-z_]+)+$` da especificação, e implementações que não conhecem esses tipos
simplesmente os ignoram.

Especificação oficial da base: <https://invent.kde.org/network/kdeconnect-meta/-/blob/master/protocol.md>.
As fixtures em [`fixtures/`](fixtures) são lidas pelos testes do Linux **e** do Android: mudar
um pacote é mudar o JSON aqui, e os dois lados quebram juntos.

## Base (KDE Connect v8): o que a especificação não deixa explícito

Conferido no código do `kdeconnect-kde` e do `kdeconnect-android`.

| Item | Valor |
| --- | --- |
| Enquadramento | JSON compacto terminado em `\n`. `id` é sempre preenchido (com o horário em ms) e nunca lido. |
| Descoberta | UDP 1716, broadcast do pacote de identidade com `deviceId`, `deviceName`, `protocolVersion` e `tcpPort`. Também mDNS `_kdeconnect._udp` (TXT `id`, `protocol`). |
| Porta TCP | A primeira livre entre 1716 e 1764. |
| Handshake | Quem recebe o UDP abre o TCP e manda, em texto puro, `kdeconnect.identity` com `targetDeviceId` e `targetProtocolVersion`. **Quem abriu o TCP é o servidor TLS**; quem aceitou é o cliente. |
| Identidade segura | Depois do TLS, os dois lados mandam a identidade completa. `deviceId` e `protocolVersion` diferentes dos de antes = conexão abortada. Prazo: 1 s. Tamanho máximo antes do TLS: 8192 bytes. |
| Certificado | Autoassinado, EC P-256 (o Android antigo usa RSA 2048: aceitar os dois). Subject `CN=<deviceId>, O=KDE, OU=KDE Connect`. Validade de 1 ano antes a 10 anos depois. |
| Confiança | Antes do pareamento, qualquer certificado (TOFU). Depois, só o certificado guardado. |
| Pareamento | `kdeconnect.pair {pair: true, timestamp}` com o horário em segundos; descarta se a diferença passar de 30 min. Resposta `pair: true` aceita, `pair: false` recusa ou desfaz. Expira em 30 s. |
| Código de verificação | `SHA-256(maior ‖ menor ‖ timestamp)`, onde `maior`/`menor` são as chaves públicas em SPKI DER comparadas byte a byte sem sinal, e o timestamp vai em decimal ASCII. Os 8 primeiros dígitos hex, maiúsculos. Vetor: [`pairing-verification-vector.json`](fixtures/pairing-verification-vector.json). |
| Payload | O pacote traz `payloadSize` e `payloadTransferInfo.port`. Quem envia escuta entre 1739 e 1764 e é o **servidor TLS**; quem recebe conecta como cliente, com o certificado já pareado. `payloadSize: -1` = fluxo sem tamanho definido (usado pelas extensões de vídeo). |
| Pacote máximo | 32 MiB por linha. |

### Touchpad e teclado (`kdeconnect.mousepad.*`, base)

O celular controla o computador com o plugin padrão do KDE Connect, sem extensão. O que os nossos
lados fazem com ele:

| Campo de `kdeconnect.mousepad.request` | Efeito |
| --- | --- |
| `dx`, `dy` | Move o ponteiro (pixels, já com a velocidade e a aceleração do celular aplicadas). |
| `dx`, `dy`, `scroll: true` | Rola. O conteúdo segue os dedos: `dy` positivo (dedos para baixo) rola para cima. "Inverter a rolagem" no celular troca o sinal antes de mandar. |
| `singleclick`, `doubleclick`, `middleclick`, `rightclick` | Clica. O celular manda `singleclick` a cada toque (dois toques rápidos viram duplo clique no computador), `rightclick` no toque com dois dedos e `middleclick` com três. |
| `singlehold`, `singlerelease` | Segura e solta o botão esquerdo (toque longo e arrastar). |
| `key` | Texto, caractere por caractere. |
| `specialKey` | 1 Backspace, 2 Tab, 3 Linefeed, 4 a 7 setas (esquerda, cima, direita, baixo), 8 Page Up, 9 Page Down, 10 Home, 11 End, 12 Enter, 13 Delete, 14 Esc, 15 SysRq, 16 Scroll Lock, 17 a 20 Ctrl, Alt, Shift e Super sozinhos, 21 a 32 F1 a F12. |
| `ctrl`, `alt`, `shift`, `super` | Seguram o modificador em volta de `key` ou `specialKey` (Ctrl+C). |
| `sendAck` | Quem recebe devolve `kdeconnect.mousepad.echo` com o mesmo corpo e `isAck: true`. |

`kdeconnect.mousepad.keyboardstate {state}` vai do computador para o celular: `true` quando a entrada
é aceita. O `elod` manda `true` ao conectar. O LineageOS para PCs manda `false` até a pessoa ligar
"Controle remoto" para aquele celular nas configurações do CapivaConnect (desligado por padrão, por
celular) e manda de novo quando a chave muda; o celular mostra um aviso enquanto for `false`. Sem o
pacote (KDE Connect), o celular não mostra nada.

## Extensões `kdeconnect.elo.*`

O prefixo `elo` vem do primeiro nome do projeto. Ele fica assim de propósito: é formato de rede,
ninguém vê, e trocar quebraria a conversa entre versões.

Toda extensão entra em `incomingCapabilities`/`outgoingCapabilities`. O lado que não anuncia
a capacidade não recebe o pacote.

### Galeria: `kdeconnect.elo.gallery.*`

Navegar nas fotos e vídeos do outro aparelho, com miniaturas, sem montar o sistema de arquivos.

| Tipo | Sentido | Corpo |
| --- | --- | --- |
| `kdeconnect.elo.gallery.request` | quem navega → quem tem as fotos | `{requestAlbums: true}` ou `{requestItems: true, album?, before?, limit}` ou `{requestThumbnail: <itemId>, size}` ou `{requestFile: <itemId>}` |
| `kdeconnect.elo.gallery.albums` | resposta | `{albums: [{id, name, count, coverItemId}]}` |
| `kdeconnect.elo.gallery.items` | resposta | `{album?, items: [Item], hasMore}` |
| `kdeconnect.elo.gallery.thumbnail` | resposta com payload JPEG | `{itemId, size}` |
| `kdeconnect.elo.gallery.file` | resposta com payload | `{itemId, filename, mime}` |
| `kdeconnect.elo.gallery.changed` | aviso espontâneo | `{itemIds: [...]}`: itens novos (a foto que acabou de ser tirada) |

`Item`: `{id, filename, mime, takenAt (ms), size, width, height, durationMs?}`. A paginação é por
`before` (o `takenAt` do último item recebido), nunca por deslocamento: a galeria muda enquanto
alguém navega.

### Handoff: `kdeconnect.elo.handoff`

"Continuar no outro aparelho". O pacote **anuncia**, não abre: o receptor mostra a sugestão e só
abre quando o usuário tocar.

`{kind: "url" | "text", url?, text?, title, app}`. Um pacote com `{clear: true}` retira a sugestão.

### Câmera como webcam: `kdeconnect.elo.camera.*`

| Tipo | Corpo |
| --- | --- |
| `kdeconnect.elo.camera.request` | `{start: true, facing: "back" \| "front", width, height, fps}` ou `{stop: true}` |
| `kdeconnect.elo.camera` | `{streaming: true, codec: "h264", width, height, fps}` com `payloadSize: -1`; `{streaming: false}` ao parar |

O fluxo é H.264 Annex-B, pelo mesmo canal TLS de payload. No Linux vira um nó de câmera do
PipeWire, que navegadores e apps de vídeo enxergam sem módulo de kernel.

### Espelhamento e controle da tela: `kdeconnect.elo.screen.*`

| Tipo | Corpo |
| --- | --- |
| `kdeconnect.elo.screen.request` | `{start: true, maxSize, bitrate}` ou `{stop: true}` |
| `kdeconnect.elo.screen` | `{streaming: true, codec: "h264", width, height}` com `payloadSize: -1` |
| `kdeconnect.elo.screen.input` | `{action: "down" \| "move" \| "up", x, y}` (0 a 1, relativo à tela) ou `{action: "back" \| "home" \| "recents"}` ou `{text}` ou `{action: "key", key: "backspace" \| "enter" \| "tab" \| "escape" \| "left" \| "right" \| "up" \| "down"}` |

### Proposta: a tela do PC no celular (`kdeconnect.elo.screen.*` no sentido inverso)

Estado: **proposta**, nada implementado. Segunda etapa do controle remoto: ver a tela do LineageOS
para PCs (ou do GNOME) no celular e controlar com toques. Reaproveita a extensão de tela acima com
os papéis trocados: quem **vê** manda `screen.request` e `screen.input`, quem **mostra** manda
`screen`. Como as capacidades são por tipo, os dois papéis convivem nos dois lados; nada muda para
quem já espelha o celular no PC.

Acréscimos, todos opcionais e ignorados por quem não conhece:

| Tipo | Campo novo | Uso |
| --- | --- | --- |
| `screen.request` | `fps` (padrão 30) | Taxa máxima pedida. |
| `screen.request` | `{sync: true}` | Pede um quadro chave (depois de perder quadros). |
| `screen` | `{streaming: false, reason}` | `denied` (a pessoa recusou no PC), `locked` (tela bloqueada), `busy` (outro celular está vendo), `not_allowed` (controle remoto deste celular desligado), `stopped`. |
| `screen` | `displayId` | Qual tela do PC está sendo mostrada. Mudou de tamanho ou de tela: um `screen` novo com um payload novo. |
| `screen.input` | `{action: "scroll", x, y, dx, dy}` | Rolagem no ponto. |
| `screen.input` | `{action: "rightclick", x, y}` | Botão direito no ponto (toque longo no celular). |

**No PC (CapivaConnect, LineageOS para PCs):**

1. Só para celular pareado **com o controle remoto ligado** (a mesma chave da etapa 1). Senão,
   `screen {streaming: false, reason: "not_allowed"}`.
2. **Consentimento a cada sessão**: o pedido abre o diálogo de captura do sistema
   (`MediaProjectionManager.createScreenCaptureIntent`, tela inteira). Com isso vêm de graça o chip de
   compartilhamento da barra de status, os indicadores de privacidade e o "Parar" do sistema. Ninguém
   no PC para aceitar = não há sessão.
3. Captura: `VirtualDisplay` da MediaProjection espelhando a tela em foco (a do cursor), com
   `VirtualDisplayConfig.setDisplayIdToMirror` (oculta, o app é da plataforma); sem ela, a tela
   principal. Tamanho pelo `maxSize` (lado maior, dimensões pares).
4. Encoder: `MediaCodec` `video/avc` pelo nome `c2.pc.avc.encoder` (VA-API do próprio sistema), com
   `c2.android.avc.encoder` de reserva. Sem quadros B (`KEY_MAX_B_FRAMES 0`), `KEY_LOW_LATENCY`,
   `KEY_PRIORITY 0`, quadro chave a cada 2 s, `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 100 ms (tela parada
   gasta quase nada e quem entra no meio recebe imagem), VBR no `bitrate` pedido. SPS e PPS antes de
   cada quadro chave, Annex-B.
5. Transporte: o payload `payloadSize: -1` de sempre, um socket TLS **separado** do link de pacotes
   (o PC é o servidor TLS em 1739 a 1764, o celular conecta com o certificado pareado). Fila medida em
   tempo (150 ms): cheia, descarta o que não é quadro chave e pede um quadro chave ao encoder
   (`PARAMETER_KEY_REQUEST_SYNC_FRAME`). TCP basta numa rede local; RTP/UDP só se a medição mostrar
   atraso que a fila não resolve.
6. Entrada: `screen.input` usa o mouse e o teclado virtuais da etapa 1. `x, y` (0 a 1) viram pixels
   da tela mostrada; o ponteiro vai até lá com um movimento relativo calculado a partir de
   `VirtualMouse.getCursorPosition()` (o cursor real aparece e anda), e `down`/`move`/`up` apertam,
   arrastam e soltam o botão esquerdo. `back`/`home`/`recents` viram as teclas do Android
   (`KEYCODE_BACK`, `KEYCODE_HOME`, `KEYCODE_RECENT_APPS`); `text` e `key` passam pelo teclado virtual.
7. Fim da sessão: o celular manda `stop`, desconecta, o PC bloqueia ou troca de usuário, ou a pessoa
   toca em Parar no chip do sistema ou na notificação de controle remoto. O PC responde
   `screen {streaming: false, reason}`.

**No celular:** tela "Ver o computador": `SurfaceView` decodificada por `MediaCodec` `video/avc`
(`KEY_LOW_LATENCY` quando o decoder tem `FEATURE_LowLatency`), unidades NAL separadas pelos códigos de
início, SPS e PPS com `BUFFER_FLAG_CODEC_CONFIG`, cada quadro mostrado assim que sai (sem relógio de
apresentação). Dois modos: **toque direto** (toque clica no ponto, toque longo é o botão direito,
arrastar arrasta, dois dedos rolam, pinça amplia só no celular) e **touchpad** (a etapa 1 por cima da
imagem). O teclado da etapa 1 vale nos dois.

**Latência e banda (rede local, Wi-Fi 5):** captura e codificação 10 a 20 ms, rede 5 a 30 ms,
decodificação 5 a 15 ms, exibição até 16 ms: alvo de 50 a 80 ms do PC até a tela do celular.
Padrões: `maxSize` 1600, 30 fps, 6 Mbit/s (1920 px a 60 fps pede uns 12 Mbit/s). Tela de desktop é
quase toda parada, então a média real fica bem abaixo do teto.

**Linux de graça:** o `elo-gtk` já é um visualizador desta extensão (`mirror.rs`), então o GNOME
também poderia ver a tela do LineageOS para PCs.

Na galeria, `kdeconnect.elo.gallery.thumbnail` **sem payload** e com `missing: true` quer dizer que não
há miniatura para o item (vídeo sem prévia, arquivo ilegível): o pedido não fica pendurado.

### Área de transferência com arquivos e imagens: `kdeconnect.elo.clipboard.file`

Complementa o `kdeconnect.clipboard` da base, que só leva texto. Copiou uma imagem ou um arquivo
num aparelho, ele chega na área de transferência do outro: colar no WhatsApp anexa a foto, colar no
Nautilus cola o arquivo.

`{filename, mime}` com payload. Quem recebe guarda o arquivo numa pasta própria e põe na área de
transferência: no Linux, imagem como imagem e outros arquivos como arquivo copiado (`x-special/gnome-copied-files`);
no Android, um `content://` do app, que os apps que aceitam colar imagem anexam.

Limite de 50 MB: acima disso, use o compartilhamento normal.

### Chamadas: `kdeconnect.elo.telephony.action`

Complementa o `kdeconnect.telephony` da base: `{action: "answer" | "reject" | "hangup"}`, ou
`{action: "call", number}` para o celular discar (o "Ligar" da busca do GNOME e das mensagens).
