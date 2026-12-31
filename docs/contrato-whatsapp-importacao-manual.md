# Contrato: importação manual da conexão WhatsApp (piloto assistido)

O Embedded Signup só funciona para qualquer cliente depois da verificação da empresa e do App Review da Meta.
Até lá, o piloto conecta a WABA do estabelecimento **informando a credencial à mão**. O Embedded Signup
continua igual ([contrato](contrato-fonte-agenda-whatsapp.md)); os dois convivem, e um estabelecimento tem
sempre uma única conexão, com a origem registrada.

Depois de conectado, **nada muda entre os dois modos**: envio, webhook, bot, templates e a prontidão
`WHATSAPP` leem a mesma conexão.

Erros seguem o padrão `{"error": "mensagem"}`.

---

## 1. Endpoint

`POST /api/integrations/whatsapp/manual` — dono ou gerente, sempre para o estabelecimento da sessão.

```json
{
  "wabaId": "102290129340398",
  "phoneNumberId": "106540352242922",
  "accessToken": "EAAG…",
  "displayPhoneNumber": "+55 11 4000-0000",
  "businessId": "2729063490586005",
  "pin": "123456"
}
```

| Campo | Regra |
|---|---|
| `wabaId`, `phoneNumberId` | Obrigatórios, só dígitos |
| `accessToken` | Obrigatório. Token da WABA **deste** estabelecimento, 20 a 1024 caracteres, sem espaço. Token de app (`id\|segredo`) é recusado |
| `displayPhoneNumber` | Opcional. Só é usado se a Meta não devolver o número de exibição |
| `businessId` | Opcional, só dígitos |
| `pin` | Opcional, 6 dígitos. **Só com ele** a API registra o número na Cloud API (`/register`), e ele passa a ser o PIN da verificação em duas etapas. Sem ele, o número é considerado já registrado |

O que a API faz, nesta ordem:

1. **Confere o token na Meta**: lista os números da `wabaId` com o token e exige que `phoneNumberId` esteja
   entre eles. Isso prova que o token acessa a WABA e que o número é dela.
2. Só então guarda o token cifrado e marca a origem `MANUAL`, com quem importou e quando.
3. **Assina o webhook da WABA** (`subscribed_apps`). Se a Meta recusar, a conexão vale mesmo assim e o erro
   fica em `webhookError` (o envio funciona; o bot não recebe mensagens até a assinatura dar certo).
4. Registra o número, se veio `pin`.
5. Lê as permissões do token (informativo) e cria os templates que faltam na WABA.

Resposta (`200`): a mesma de `GET /api/integrations/whatsapp`, que ganhou cinco campos:

```json
{
  "status": "CONNECTED",
  "active": true,
  "source": "MANUAL",
  "importedBy": "id do usuário que importou",
  "importedAt": "2027-01-10T15:31:40Z",
  "webhookSubscribedAt": "2027-01-10T15:31:41Z",
  "webhookError": null,
  "…": "demais campos do contrato do Embedded Signup"
}
```

| Campo | Valores |
|---|---|
| `source` | `MANUAL` ou `EMBEDDED_SIGNUP`; `null` se nunca conectou |
| `importedBy`, `importedAt` | Só na origem `MANUAL`: quem informou a credencial vigente e quando |
| `webhookSubscribedAt` | Quando o webhook da WABA foi assinado pela última vez; `null` se não está assinado |
| `webhookError` | Motivo da recusa da assinatura, já sem segredo; `null` se deu certo |

Erros:

| Status | Quando | Efeito |
|---|---|---|
| `400` | Id não numérico, token ausente ou fora do formato, PIN ou `displayPhoneNumber` inválido | Nada muda |
| `401` / `403` | Sem sessão / profissional | Nada muda |
| `409` | O número já está conectado a outro estabelecimento | Nada muda |
| `502` | A Meta recusou o token, a WABA ou o número | Ver abaixo |
| `503` | Ambiente sem credenciais da Meta e sem modo simulado | Nada muda |

No `502` da conferência (passo 1) o token **não é guardado**. Se já havia uma conexão `CONNECTED`, ela
continua como estava. Se não havia, a conexão fica `ERROR` com `lastError` e `active: false`: a prontidão
`WHATSAPP` continua pendente. Se a Meta recusar o registro do número (passo 4), a conexão fica `ERROR` com o
token guardado, e `POST /reconnect` com o `pin` certo conclui.

### Substituir, desconectar e reconectar

| Ação | Como |
|---|---|
| Trocar o token (ou a WABA/número) | `POST /manual` de novo. Substitui a conexão inteira |
| Repetir as etapas na Meta com o token guardado (ex.: reassinar o webhook) | `POST /reconnect` sem corpo (dono). A origem continua `MANUAL` |
| Desconectar | `DELETE /api/integrations/whatsapp` (dono). Apaga token e PIN |
| Reconectar depois de desconectar | `POST /manual` com o token (o `/reconnect` sem corpo responde `409`: não há credencial guardada) |
| Migrar para o Embedded Signup | `POST /connect` normalmente. A origem vira `EMBEDDED_SIGNUP` |

---

## 2. Segurança

- **Token e PIN nunca saem**: não aparecem em resposta, mensagem de erro, log nem em `lastError` /
  `webhookError`. Mensagens de erro da Meta passam por um filtro que remove tokens antes de irem para
  qualquer lugar. As mensagens de validação não repetem o valor recebido.
- **Em repouso**: `access_token_enc` e `registration_pin_enc` cifrados com AES-256-GCM, com a chave
  `WHATSAPP_TOKEN_ENCRYPTION_KEY` do ambiente — exatamente como no Embedded Signup. Desconectar apaga os dois.
- **Não existe token global**: a credencial é sempre de um estabelecimento e fica na linha dele em
  `whatsapp_connections`, protegida por Row Level Security. Nenhuma variável de ambiente guarda token de
  WABA, e `whatsappPhoneId` solto em `PUT /api/tenant` continua sem efeito.
- **Isolamento**: o mesmo `phoneNumberId` não fica `CONNECTED` em dois estabelecimentos (`409`).
- **Rastro**: `source`, `imported_by`, `imported_at`, `connected_by` e `connected_at` na própria conexão. A
  trilha `audit_events` (LGPD) não recebe evento desta operação.
- **Trânsito**: o token vai no corpo de um `POST` autenticado, por HTTPS. Não o envie por e-mail, chat ou
  planilha; gere, cole no painel e descarte.

---

## 3. Passo a passo do piloto

Os passos no painel da Meta abaixo são o caminho esperado, mas **não foram exercitados contra a Meta real**
(os testes usam uma Graph API falsa). Valide com o primeiro estabelecimento antes de repetir com os demais.

**Antes (uma vez, no ambiente)**

1. `WHATSAPP_SIMULATED=false`, `META_APP_ID`, `META_APP_SECRET`, `META_CONFIG_ID` e
   `WHATSAPP_TOKEN_ENCRYPTION_KEY` configurados (a API em produção não sobe sem eles).
2. No app Meta, webhook do WhatsApp apontando para `https://<api>/api/bot/whatsapp` com o
   `WHATSAPP_VERIFY_TOKEN` e o campo `messages` assinado.

**Para cada estabelecimento**

1. O estabelecimento precisa ter, no Gerenciador de Negócios dele, uma conta do WhatsApp Business (WABA) com
   o número já ativo na **Cloud API**.
2. Gere um **token de usuário do sistema** com acesso só a essa WABA, **emitido para o nosso app**
   (`META_APP_ID`), com as permissões `whatsapp_business_management` e `whatsapp_business_messaging`, sem
   expiração. Um usuário do sistema por estabelecimento: não reutilize um token que enxergue várias WABAs.
   - O token precisa ser do nosso app porque `subscribed_apps` assina o app **dono do token**, e o webhook só
     é aceito com a assinatura do nosso `META_APP_SECRET`. Token de outro app: o envio funciona, o bot não.
3. Anote o **WABA ID** e o **Phone number ID** (WhatsApp Manager → Configuração da API).
4. No painel do estabelecimento (logado como dono ou gerente), informe os três valores em
   `POST /api/integrations/whatsapp/manual`. Só mande `pin` se o número ainda não estiver registrado na
   Cloud API ou se for preciso registrá-lo de novo.
5. Confira a resposta:
   - `status: "CONNECTED"`, `active: true`, `source: "MANUAL"`;
   - `displayPhoneNumber` é o número certo;
   - `webhookSubscribedAt` preenchido. Se vier `webhookError`, corrija a permissão do token e chame
     `POST /reconnect` sem corpo;
   - `scopes` lista as duas permissões (lista vazia = a Meta não deixou ler; não bloqueia).
6. `GET /api/integrations/whatsapp/templates`: os 10 templates ficam `PENDING` até a Meta aprovar. Chame
   `POST /templates/sync` para atualizar. Mensagem com template não aprovado é recusada pela Meta.
7. `GET /api/tenant/readiness`: `WHATSAPP` não pode mais estar em `missing`.
8. Teste de ponta a ponta: mande "oi" para o número (o bot responde) e faça um agendamento pelo link público
   (o código de verificação chega depois que o template de autenticação for aprovado).

**Problemas comuns**

| Sintoma | Causa provável | O que fazer |
|---|---|---|
| `502` com código `190` | Token inválido, expirado ou revogado | Gerar outro e importar de novo |
| `502` com código `100` | O token não enxerga a WABA informada | Conferir o `wabaId` e o acesso do usuário do sistema |
| `502` "não pertence a esta conta" | `phoneNumberId` de outra WABA | Conferir os ids |
| `409` | Número já conectado em outro estabelecimento | Desconectar lá primeiro |
| Conexão passou a `ERROR` sozinha | A Meta recusou o token num envio | Importar um token novo |
| Bot não responde, envio funciona | Webhook não assinado (`webhookError`) ou token de outro app | Ver passo 2 e `POST /reconnect` |

**Ao sair do piloto**: quando o Embedded Signup estiver liberado, o dono conecta por ele (`POST /connect`) e
a origem passa a `EMBEDDED_SIGNUP`. Revogue na Meta o token manual que deixou de ser usado.
