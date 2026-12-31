# Contrato: fonte da agenda do profissional e WhatsApp por estabelecimento

Duas mudanças que afetam a liberação do link público (`GET /api/tenant/readiness`):

1. O profissional só é elegível se tiver uma **fonte da agenda** definida.
2. O requisito `WHATSAPP` só fica pronto com uma **conexão ativa** do WhatsApp Business do próprio
   estabelecimento, feita pelo Embedded Signup da Meta.

Erros seguem o padrão `{"error": "mensagem"}`.

---

## 1. Fonte da agenda do profissional

### Regra

| `source` | Quando | Elegível |
|---|---|---|
| `GOOGLE` | O profissional tem o Google Agenda conectado | sim |
| `INTERNAL` | Alguém declarou que ele usa somente a agenda interna da Temlina | sim |
| `NONE` | Nenhuma das duas | **não** |

Profissional `NONE` (mesmo ativo, com serviço e horários):

- não aparece em `professionals` nem conta para `items` de `GET /api/public/{slug}`;
- não pode ser escolhido em `availability`, `availability/calendar` e `POST .../appointments` do link
  público (`400 Este profissional não realiza o serviço escolhido`);
- não é oferecido pelo bot do WhatsApp;
- nunca é escolhido pelo rodízio (em qualquer canal, inclusive painel com "qualquer profissional");
- não conta para `PROFESSIONAL_SETUP`.

O que **não muda**: agendamentos já existentes dele continuam na agenda, com lembrete, cancelamento,
conclusão e pagamento. A equipe continua vendo e editando o profissional, e ainda pode criar ou remarcar no
painel **escolhendo explicitamente** esse profissional (`POST /api/appointments/manual` com `professionalId`).
O cliente que tentar remarcar pelo link para um profissional `NONE` recebe o mesmo `400` acima (ou `409` se
nenhum profissional elegível fizer o serviço); cancelar continua funcionando.

Precedência e troca:

- **Google prevalece.** Ao concluir a conexão do Google, a declaração de agenda interna vigente é
  revogada automaticamente (motivo `GOOGLE_CONNECTED`).
- **Desconectar o Google** (`DELETE /api/integrations/google/disconnect`) sem declarar a agenda interna
  deixa o profissional `NONE`. Para continuar recebendo, declare a agenda interna depois de desconectar.
- Declarar a agenda interna com o Google conectado responde `409`: desconecte o Google primeiro.

### Endpoints

Permissão: dono e gerente para qualquer profissional do estabelecimento; o profissional só para si
(`403` para outro; `404` se o profissional é de outro estabelecimento).

| Método e rota | O que faz |
|---|---|
| `GET /api/professionals/{id}/agenda-source` | Situação atual |
| `PUT /api/professionals/{id}/agenda-source/internal` | Declara "uso somente a agenda interna". Sem corpo. Idempotente |
| `DELETE /api/professionals/{id}/agenda-source/internal` | Revoga a declaração. Idempotente |

Resposta das três:

```json
{
  "professionalId": "…",
  "source": "INTERNAL",
  "eligible": true,
  "googleConnected": false,
  "internalDeclaredAt": "2027-01-10T15:31:40Z",
  "internalDeclaredBy": "id do usuário que declarou"
}
```

`internalDeclaredAt` e `internalDeclaredBy` são `null` quando não há declaração vigente.

Campos novos em respostas que já existiam:

- `GET /api/professionals` e `GET /api/professionals/{id}`: `agendaSource` (`GOOGLE`, `INTERNAL` ou `NONE`).
- `GET /api/rotation`: `eligible` (boolean) em cada linha. Quem não recebe (inativo ou sem fonte) vai para o
  fim da fila e nunca tem `next: true`.

### Auditoria

Tabela `professional_agenda_declarations`: uma linha por declaração, com `declared_by`, `declared_at` e,
quando revogada, `revoked_by`, `revoked_at` e `revoked_reason` (`REVOKED` ou `GOOGLE_CONNECTED`). Nada é
apagado; a declaração vigente é a que tem `revoked_at` nulo (no máximo uma por profissional). A conexão do
Google continua registrada em `integration_tokens` (`created_at`).

### Migração dos dados existentes (V15)

Nenhum dado é apagado nem alterado. Depois do deploy:

- profissional que **já tem Google conectado** continua elegível (`GOOGLE`);
- todos os outros ficam `NONE` e saem do link público, do rodízio e do bot **até alguém escolher**;
- se nenhum profissional do estabelecimento ficar elegível, `readiness` passa a listar `PROFESSIONAL_SETUP`
  e o link público responde `bookingEnabled: false`.

O painel deve mostrar a pendência (`agendaSource: "NONE"`) e oferecer as duas opções: conectar o Google ou
declarar a agenda interna.

---

## 2. WhatsApp por estabelecimento (Meta Embedded Signup)

Não existe mais token global (`WHATSAPP_TOKEN` deixou de ser lido). Cada estabelecimento conecta o próprio
WhatsApp Business, e todo envio usa o token e o `phoneNumberId` dessa conexão.

> Enquanto o Embedded Signup não está liberado pela Meta, o piloto conecta pela importação manual:
> [contrato-whatsapp-importacao-manual.md](contrato-whatsapp-importacao-manual.md). A resposta abaixo ganhou os
> campos `source`, `importedBy`, `importedAt`, `webhookSubscribedAt` e `webhookError`, descritos lá.

### Fluxo

1. O painel chama `GET /api/integrations/whatsapp` e usa `signup.appId`, `signup.configId` e
   `signup.graphApiVersion` para abrir o Embedded Signup (SDK da Meta, `FB.login` com `config_id`,
   `response_type: "code"`).
2. Ao terminar, a Meta entrega ao navegador o **código temporário** e, pelo evento `WA_EMBEDDED_SIGNUP`,
   os ids `waba_id`, `phone_number_id` e `business_id`.
3. O painel envia tudo em `POST /api/integrations/whatsapp/connect`.
4. A API troca o código pelo token (com o app id e o app secret do ambiente), confere que o número pertence
   à WABA, assina o webhook da WABA (`subscribed_apps`), registra o número (`register`) e cria os templates.

### Endpoints

Todos em `/api/integrations/whatsapp`, sempre para o estabelecimento do token de sessão.

| Método e rota | Quem | O que faz |
|---|---|---|
| `GET` | dono, gerente | Situação da conexão e dados para abrir o Embedded Signup |
| `POST /connect` | dono | Finaliza a conexão com o código e os ids |
| `POST /reconnect` | dono | Com `code`: igual a `/connect`. Sem corpo: repete as etapas na Meta com o token guardado |
| `DELETE` | dono | Desconecta: apaga token e PIN localmente. Idempotente |
| `GET /templates` | dono, gerente | Situação dos templates |
| `POST /templates/sync` | dono | Cria os templates que faltam e atualiza os status. Idempotente |

Corpo de `/connect` (e, opcionalmente, de `/reconnect`):

```json
{
  "code": "código temporário do Embedded Signup",
  "wabaId": "102290129340398",
  "phoneNumberId": "106540352242922",
  "businessId": "2729063490586005",
  "pin": "123456"
}
```

- `wabaId` e `phoneNumberId`: obrigatórios, só dígitos. `businessId`: opcional.
- `pin`: opcional, 6 dígitos. É o PIN da verificação em duas etapas do número. Sem ele, a API gera um e
  guarda cifrado. Informe se o número já tinha PIN, ou em `/reconnect` para forçar um novo registro.

Resposta de `GET`, `/connect`, `/reconnect` e `DELETE`:

```json
{
  "status": "CONNECTED",
  "mode": "REAL",
  "active": true,
  "simulated": false,
  "wabaId": "102290129340398",
  "phoneNumberId": "106540352242922",
  "displayPhoneNumber": "+55 11 4000-0000",
  "businessId": "2729063490586005",
  "scopes": ["whatsapp_business_management", "whatsapp_business_messaging"],
  "connectedAt": "2027-01-10T15:31:40Z",
  "updatedAt": "2027-01-10T15:31:40Z",
  "disconnectedAt": null,
  "lastError": null,
  "signup": { "appId": "…", "configId": "…", "graphApiVersion": "v21.0" }
}
```

| Campo | Valores |
|---|---|
| `status` | `NOT_CONNECTED` (nunca conectou), `CONNECTED`, `ERROR` (uma etapa na Meta falhou ou o token foi recusado), `DISCONNECTED` |
| `mode` | `REAL`, `SIMULATED` (desenvolvimento) ou `UNAVAILABLE` (ambiente sem credenciais da Meta) |
| `active` | `true` é exatamente o que libera o requisito `WHATSAPP` da prontidão |
| `lastError` | Mensagem já sem token, código ou segredo. Pode ser mostrada ao dono |

**O token nunca aparece** em resposta, log ou mensagem de erro. No banco fica só cifrado (AES-256-GCM).

Erros:

| Status | Quando |
|---|---|
| `400` | Id não numérico, `code` ausente (modo real) ou PIN fora do formato |
| `403` | Não é o dono |
| `409` | O número já está conectado a outro estabelecimento; `/reconnect` sem credencial guardada; `/templates/sync` sem conexão ativa |
| `502` | A Meta recusou. Se foi na troca do código, nada muda. Se foi depois, a conexão fica `ERROR` com `lastError`, e `/reconnect` (sem corpo, ou só com `pin`) tenta de novo sem novo Embedded Signup |
| `503` | Ambiente sem credenciais da Meta e sem modo simulado |

### Templates

`GET /templates` e `POST /templates/sync` devolvem:

```json
[
  { "key": "BOOKING_CONFIRMED", "name": "agendamento_confirmado", "language": "pt_BR",
    "category": "UTILITY", "status": "PENDING", "lastError": null, "checkedAt": "2027-01-10T15:31:41Z" }
]
```

São 10 templates (1 de autenticação com botão de copiar código e 9 utilitários). `status` vem da Meta
(`PENDING`, `APPROVED`, `REJECTED`, `PAUSED`...), ou `ERROR` (a criação falhou, ver `lastError`) ou
`SIMULATED`. A aprovação é da Meta e pode levar de minutos a dias: chame `/templates/sync` para atualizar.
Mensagem com template ainda não aprovado é recusada pela Meta e a notificação fica como falha.

### Webhook

`/api/bot/whatsapp` não muda. O estabelecimento é achado pelo `metadata.phone_number_id` do evento, agora
entre as conexões com `status = CONNECTED`. Número desconhecido ou desconectado é ignorado (`200`).

### Mudanças em contratos que já existiam

- `readiness`: `WHATSAPP` exige `active: true`. Preencher `whatsappPhoneId` não libera mais nada.
- `PUT /api/tenant`: `whatsappPhoneId` **não é mais aceito** (é ignorado). `GET /api/tenant` ainda devolve o
  campo, mas ele é legado: use `GET /api/integrations/whatsapp`.
- Estabelecimento que tinha `whatsappPhoneId` preenchido à mão fica com `WHATSAPP` pendente (link fechado)
  até conectar pelo Embedded Signup. O valor antigo continua na coluna `tenants.whatsapp_phone_id`.

### Configuração por ambiente

| Variável | Para quê |
|---|---|
| `META_APP_ID` | Id do app Meta |
| `META_APP_SECRET` | Segredo do app: troca do código e assinatura do webhook (`WHATSAPP_APP_SECRET` é o nome antigo, ainda aceito) |
| `META_CONFIG_ID` | Id da configuração do Embedded Signup (Facebook Login for Business) |
| `META_GRAPH_API_VERSION` | Versão da Graph API (padrão `v21.0`) |
| `WHATSAPP_TOKEN_ENCRYPTION_KEY` | Chave que cifra os tokens no banco. Trocar invalida todas as conexões |
| `WHATSAPP_VERIFY_TOKEN` | Token de verificação do webhook (já existia) |
| `WHATSAPP_SIMULATED` | `true` (padrão fora de produção): modo simulado |

- **Produção** não sobe sem `META_APP_ID`, `META_APP_SECRET`, `META_CONFIG_ID` e
  `WHATSAPP_TOKEN_ENCRYPTION_KEY`, e o modo simulado é sempre desligado.
- **Modo simulado**: `/connect` aceita qualquer `code`, não chama a Meta, grava a conexão com
  `simulated: true` e sem token; mensagens só aparecem no log (`[WhatsApp simulado]`); templates ficam
  `SIMULATED`. Uma conexão simulada não vale fora do modo simulado.
- Fora do modo simulado, sem conexão ativa o envio **falha** (a notificação fica para nova tentativa e depois
  como falha); nunca é tratado como enviado.

### O que depende da Meta

- App Meta com o produto WhatsApp e Facebook Login for Business, com uma configuração de Embedded Signup
  (gera o `META_CONFIG_ID`).
- Acesso avançado às permissões `whatsapp_business_management` e `whatsapp_business_messaging` (App Review)
  e verificação da empresa como Tech Provider. Sem isso só contas de teste do próprio app conseguem conectar.
- Webhook do app apontando para `https://<api>/api/bot/whatsapp` com o `WHATSAPP_VERIFY_TOKEN` e o campo
  `messages` assinado.
- Aprovação de cada template em cada WABA conectada.

Até a aprovação, o fluxo é coberto pelos testes automatizados contra uma Graph API falsa
(`WhatsAppConnectionIntegrationTest`) e pode ser exercitado no painel em modo simulado.
