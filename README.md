# agenda-api (backend do MVP)

API de agendamento automatizado para barbearias, salões de cabelo e manicure/pedicure.
Java 21 · Spring Boot 4 · PostgreSQL (Row Level Security por estabelecimento) · Flyway · Redis · Docker.

## O que o MVP faz

| Área | Funcionalidades |
|---|---|
| Estabelecimento | Cadastro self-service (cria o dono e devolve o token), logo e cores, endereço, telefone, horário de funcionamento (vitrine), antecedência mínima de cancelamento, horas para conclusão automática |
| Equipe | O dono cria profissionais e gerentes; cada profissional define a própria janela de trabalho, grade (padrão 30 min), intervalo entre clientes, folgas e se trabalha em feriado; duração e preço de cada serviço e combo |
| Catálogo | Serviços e combos pré-configurados pelo dono ou gerente |
| Disponibilidade | Horário pedido livre? Se não, sugere os 3 próximos **depois** do pedido; "qualquer disponível" (horário mais cedo, desempate por menos atendimentos no dia); profissional preferido tem prioridade por 7 dias; mínimo de 1 h e máximo de 30 dias; feriados nacionais sem expediente por padrão |
| Link público | Vitrine, busca de horário, **reserva de 10 min** + código por WhatsApp, confirmação, área do cliente (ver, cancelar, remarcar), limite de 2 agendamentos ativos |
| Painel | Agenda por período, concluir, marcar falta, cancelar (o cliente recebe sugestão de novo horário), clientes com **nível de faltas**, bloquear e desbloquear (o cliente é avisado) |
| Notificações | Sino do painel, e-mail (SMTP configurável) e WhatsApp para a equipe; lembretes ao cliente nos horários que o dono configurar |
| Bot de WhatsApp | Menus para agendar, ver, cancelar e remarcar; dúvidas (preços, horário, endereço) |
| Em segundo plano | Expira reservas, conclui atendimentos esquecidos, enfileira lembretes, envia notificações |

## Pré-requisitos

- Docker Desktop aberto, com **"Engine running"** (o login é opcional)
- Java 21 e o IntelliJ IDEA
- Maven: use o wrapper do seu projeto (`mvnw`, `mvnw.cmd` e a pasta `.mvn/`, que **não vêm neste zip**) ou o Maven do próprio IntelliJ

## Como rodar (dia a dia: banco e Redis no Docker, aplicação no IntelliJ)

Você **não precisa conhecer nenhuma credencial existente**: o Compose cria um Postgres novo, exclusivo deste projeto.
Os valores padrão de desenvolvimento (já são os padrões do `application.yaml`, então não precisa configurar nada):

| O quê | Usuário | Senha |
|---|---|---|
| Dono do banco (usado pelo Flyway) | `agenda_owner` | `agenda_owner` |
| Usuário da aplicação (sujeito ao RLS) | `agenda_app` | `agenda_app` |

**1. Suba o banco e o Redis**

```bash
docker compose up -d db redis
docker compose ps
```

Espere o banco mostrar `STATUS: healthy`.

**2. Rode a aplicação**: no IntelliJ, clique no ▶ de `AgendaApiApplication`.
No log, procure `Successfully applied N migrations` (ou `Schema ... is up to date` se já tiverem sido aplicadas).

**3. Confira que subiu**

```bash
curl localhost:8080/actuator/health
```

Deve responder `{"status":"UP"}`.

**4. Teste o fluxo completo**: abra o arquivo `requests.http` no IntelliJ e rode as requisições de cima para baixo
(cadastro, profissional, serviços, horários, reserva pública, confirmação, agenda, bloqueio, bot).
Ele guarda os tokens e ids sozinho. **Ajuste a variável `@at`** no topo para uma data útil, entre 1 hora e 30 dias a partir de hoje.

> O WhatsApp é **simulado** em desenvolvimento (`WHATSAPP_SIMULATED=true`, o padrão): conectar o número não chama a
> Meta, e o código de verificação, os lembretes e as respostas do bot aparecem no **log da aplicação**, em linhas
> `[WhatsApp simulado]`. É de lá que você copia o código no passo 17.

## Rodando tudo no Docker (banco, Redis e API)

```bash
docker compose up --build
```

A API sobe em `http://localhost:8080`. Na primeira vez, o build baixa as dependências e demora.

## Testes

```bash
mvn test                      # suíte Java
bash deploy/backup.test.sh    # script de backup, com docker/rclone/curl simulados
```

`TenantIsolationTest`, `MigrationConstraintsTest` e `ApiIntegrationTest` usam Testcontainers e **precisam do Docker aberto**.
O `ApiIntegrationTest` sobe a API inteira contra Postgres e Redis reais e cobre health/readiness, cabeçalhos,
formato dos erros e permissões por papel e por estabelecimento. O GitHub Actions (`.github/workflows/ci.yml`)
roda os dois comandos a cada push/PR e falha se qualquer teste quebrar.

## Produção

Tudo o que é de produção fica em `deploy/`. A API roda com `SPRING_PROFILES_ACTIVE=prod`.

### O que o perfil `prod` muda

- **Não sobe com configuração insegura.** O `ProdConfigValidator` aborta a inicialização, listando só os nomes
  das propriedades, se faltar ou estiver fraco/com valor de exemplo: `JWT_SECRET`, `DB_APP_PASSWORD`,
  `DB_OWNER_PASSWORD`, `REDIS_PASSWORD`, `META_APP_ID`, `META_APP_SECRET`, `META_CONFIG_ID`,
  `WHATSAPP_TOKEN_ENCRYPTION_KEY`, `WHATSAPP_VERIFY_TOKEN`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`; se o modo
  simulado do WhatsApp estiver ligado; e se `FRONTEND_URL`, `GOOGLE_REDIRECT_URI` ou alguma origem de
  `CORS_ORIGINS` não for `https://` de um domínio público (nada de `localhost` nem `*`).
- **Logs em JSON** (formato ECS, uma linha por evento) com `requestId`, `tenantId` e `userId`.
- **IP e esquema do cliente** vêm do proxy (`X-Forwarded-*`), o que mantém o limite por IP funcionando.

Valem em qualquer perfil:

- Toda resposta leva `X-Request-Id` (o do proxy, se vier; senão um novo) e os cabeçalhos de segurança
  (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Content-Security-Policy` e, em HTTPS, `Strict-Transport-Security`).
- Erro inesperado vira `500 {"error":"Erro interno..."}`; o stacktrace vai só para o log, com o `requestId`.
- Telefone e e-mail saem mascarados no log; corpo de mensagem, código e token não são logados em produção.
- Os DTOs de entrada têm limite de tamanho (Bean Validation): acima do limite, `400 {"error":"Campo '...' inválido: ..."}`.

### Health e monitoramento

| Endpoint (público) | Verifica | Para quê |
|---|---|---|
| `/actuator/health/liveness` | processo de pé | reinício automático |
| `/actuator/health/readiness` | banco **e** Redis | healthcheck do container, monitor externo (UptimeRobot) |
| `/actuator/health` | tudo | compatibilidade |

Todos respondem só `{"status":"UP"}` ou `503 {"status":"DOWN"}`, sem detalhes.

Heartbeats (opcionais; vazio = desligado), para um serviço como o Healthchecks.io alertar pela **ausência** de ping:

- `HEARTBEAT_JOBS_URL`: a API pinga a cada rodada dos jobs sem erro (no máximo 1 por minuto).
- `HEALTHCHECK_BACKUP_URL`: o `backup.sh` pinga `<URL>/start`, `<URL>` (sucesso) e `<URL>/fail`.

### Subir

```bash
cp deploy/.env.example deploy/.env     # deploy/.env nunca entra no git
# edite deploy/.env: troque TODOS os valores (segredos: openssl rand -base64 48 | tr -d '/+=\n')
docker compose -f deploy/docker-compose.prod.yml up -d --build
docker compose -f deploy/docker-compose.prod.yml ps                 # os três serviços devem ficar "healthy"
curl -fsS http://127.0.0.1:8080/actuator/health/readiness
docker compose -f deploy/docker-compose.prod.yml logs -f api        # logs JSON
```

Banco e Redis não publicam porta e ficam numa rede interna sem saída para a internet; o Redis exige senha e persiste (AOF).
A API escuta só em `127.0.0.1:${API_PORT}` do host. Quem a expõe é o **proxy HTTPS da máquina** (Caddy, nginx...),
apontando `https://api.seudominio` para `127.0.0.1:8080`. O agenda-web chama essa URL direto do navegador
(`VITE_API_URL`), por isso `CORS_ORIGINS` precisa ser o domínio do painel.

### Backup e restauração

Requisitos no host: `rclone` e `curl`. O remoto do rclone é configurado só pelas variáveis `RCLONE_CONFIG_R2_*` do `deploy/.env`.

```bash
deploy/backup.sh                                   # pg_dump comprimido -> bucket -> apaga os mais antigos que BACKUP_RETENTION_DAYS
# cron diário (crontab -e):
# 15 3 * * * /caminho/agenda-api/deploy/backup.sh >> /var/log/agenda-backup.log 2>&1

deploy/restore.sh                                  # lista os backups do bucket
deploy/restore.sh agenda-20270101T031500Z.dump     # baixa e restaura (pede confirmação; APAGA os dados atuais)
deploy/restore.sh /caminho/arquivo.dump            # restaura um arquivo local
```

A restauração para a API, roda `pg_restore --clean` em uma única transação (qualquer erro desfaz tudo) e sobe a API de novo.
Em servidor novo, suba a stack uma vez antes de restaurar: o Flyway cria o usuário `agenda_app`, que o dump referencia.
**Ensaie a restauração** em uma máquina de teste antes de depender dela.

## Configuração (variáveis de ambiente)

| Variável | Padrão | Para quê |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/agenda` | Conexão com o banco |
| `DB_APP_USER` / `DB_APP_PASSWORD` | `agenda_app` / `agenda_app` | Usuário da aplicação (RLS) |
| `DB_OWNER_USER` / `DB_OWNER_PASSWORD` | `agenda_owner` / `agenda_owner` | Usuário que roda as migrations |
| `JWT_SECRET` | valor de desenvolvimento | Assinatura dos tokens. **Troque em produção** (32+ caracteres) |
| `CORS_ORIGINS` | `http://localhost:5173,http://localhost:3000` | Origens do frontend liberadas |
| `REDIS_HOST` | `localhost` | Host do Redis (no Docker, use `redis`) |
| `REDIS_PASSWORD` | vazio | Senha do Redis. Obrigatória em produção |
| `FRONTEND_URL` | `http://localhost:5173` | URL do painel, usada nos links enviados por e-mail |
| `HEARTBEAT_JOBS_URL` | vazio | URL de ping dos jobs (ver Produção) |
| `WHATSAPP_SIMULATED` | `true` (sempre `false` em produção) | `true`: conectar não chama a Meta e as mensagens só vão para o log |
| `META_APP_ID` | vazio | Id do app Meta usado no Embedded Signup |
| `META_APP_SECRET` | vazio | Segredo do app Meta: troca do código por token e assinatura do webhook (`WHATSAPP_APP_SECRET` ainda é aceito) |
| `META_CONFIG_ID` | vazio | Id da configuração do Embedded Signup |
| `META_GRAPH_API_VERSION` | `v21.0` | Versão da Graph API (`WHATSAPP_API_VERSION` ainda é aceito) |
| `WHATSAPP_TOKEN_ENCRYPTION_KEY` | vazio | Chave que cifra o token de cada estabelecimento no banco (`openssl rand -base64 48`) |
| `WHATSAPP_VERIFY_TOKEN` | `dev-verify-token` | Token de verificação do webhook |
| `GOOGLE_CLIENT_ID` | vazio | Client ID do OAuth 2.0 do Google Cloud |
| `GOOGLE_CLIENT_SECRET` | vazio | Client Secret do OAuth 2.0 do Google Cloud |
| `GOOGLE_REDIRECT_URI` | `http://localhost:8080/api/integrations/google/callback` | URI de redirecionamento registrada no Google Cloud Console |
| `SPRING_MAIL_HOST` | vazio | Host SMTP. Vazio = e-mails simulados no log |
| `SPRING_MAIL_PORT` | `587` | Porta SMTP |
| `SPRING_MAIL_USERNAME` / `SPRING_MAIL_PASSWORD` | — | Credenciais SMTP |
| `MAIL_FROM` | `noreply@agenda.app` | Endereço remetente dos e-mails |
| `LEGAL_ENFORCE` | `true` | LGPD: bloqueia o dono sem aceite dos termos vigentes (428) e exige o aceite transacional no link público. Use `false` até o agenda-web ter as telas novas |
| `LEGAL_TERMS_VERSION` / `LEGAL_PRIVACY_VERSION` | `rascunho-1` | Versão vigente dos termos e da política. Trocar obriga os donos a aceitar de novo |
| `LEGAL_TERMS_DATE` / `LEGAL_PRIVACY_DATE` | `2026-12-30` | Data de vigência de cada documento |
| `LEGAL_TERMS_URL` / `LEGAL_PRIVACY_URL` | vazio | Link do texto publicado. Vazio = a API devolve o texto-base de `resources/legal` |
| `LEGAL_CONSENT_TRANSACTIONAL_VERSION` / `LEGAL_CONSENT_MARKETING_VERSION` | `rascunho-1` | Versão dos textos de consentimento do link público |

## Configuração do WhatsApp (por estabelecimento, Meta Embedded Signup)

A API usa a **WhatsApp Cloud API** da Meta. Não há token global: cada estabelecimento conecta o próprio WhatsApp
Business pelo painel (Embedded Signup) e todo envio usa o token e o número dele. O token fica cifrado no banco
(AES-256-GCM) e nunca aparece em resposta, log ou mensagem de erro. Contrato completo dos endpoints, do modo
simulado e da migração: [docs/contrato-fonte-agenda-whatsapp.md](docs/contrato-fonte-agenda-whatsapp.md).

**1. No app Meta** ([developers.facebook.com](https://developers.facebook.com))

1. Adicione os produtos **WhatsApp** e **Facebook Login for Business** e crie uma configuração de Embedded Signup:
   o id dela é o `META_CONFIG_ID`.
2. Em Configurações do app → Básico, copie o **ID do app** (`META_APP_ID`) e a **chave secreta** (`META_APP_SECRET`).
3. Em WhatsApp → Configuração, aponte o webhook para `https://<api>/api/bot/whatsapp` com o `WHATSAPP_VERIFY_TOKEN`
   e assine o campo `messages`.
4. Peça acesso avançado a `whatsapp_business_management` e `whatsapp_business_messaging` (App Review) e conclua a
   verificação como Tech Provider. Antes disso, só contas de teste do próprio app conseguem conectar.

**2. No ambiente**

```
WHATSAPP_SIMULATED=false
META_APP_ID=<id do app>
META_APP_SECRET=<chave secreta do app>
META_CONFIG_ID=<id da configuração do Embedded Signup>
WHATSAPP_TOKEN_ENCRYPTION_KEY=<openssl rand -base64 48>
```

Em produção a API não sobe sem esses valores. Trocar `WHATSAPP_TOKEN_ENCRYPTION_KEY` invalida as conexões: cada
estabelecimento precisa conectar de novo.

**3. Cada estabelecimento conecta**

O dono abre o Embedded Signup no painel; ao final o painel chama `POST /api/integrations/whatsapp/connect` com o código
temporário, o `wabaId` e o `phoneNumberId`. A API troca o código pelo token, assina o webhook da WABA, registra o
número e cria os templates na WABA do estabelecimento. A aprovação dos templates é da Meta:
`POST /api/integrations/whatsapp/templates/sync` atualiza a situação.

**Piloto assistido (antes do App Review):** dono ou gerente importa a conexão com o token da WABA do próprio
estabelecimento em `POST /api/integrations/whatsapp/manual`. A API confere o token na Meta antes de ativar e o guarda
cifrado como no Embedded Signup. Contrato, segurança e passo a passo:
[docs/contrato-whatsapp-importacao-manual.md](docs/contrato-whatsapp-importacao-manual.md).

> Mensagem iniciada pelo sistema (código de verificação, confirmação, lembrete) sai sempre por template aprovado.
> As respostas do bot saem como texto livre, dentro da janela de 24 h aberta pela mensagem do cliente.

## Configuração do Google Calendar (OAuth por profissional)

Cada profissional pode conectar o próprio Google Calendar. Agendamentos confirmados criam eventos automaticamente.

**1. Criar credenciais no Google Cloud Console**

1. Acesse [console.cloud.google.com](https://console.cloud.google.com) → APIs e Serviços → Credenciais
2. **Criar credenciais** → ID do cliente OAuth 2.0 → tipo **Aplicativo da Web**
3. Em **URIs de redirecionamento autorizados**, adicione:
   - `http://localhost:8080/api/integrations/google/callback` (desenvolvimento)
   - A URI do seu domínio em produção
4. Copie o Client ID e o Client Secret para o `.env`:
   ```
   GOOGLE_CLIENT_ID=<client-id>
   GOOGLE_CLIENT_SECRET=<client-secret>
   GOOGLE_REDIRECT_URI=http://localhost:8080/api/integrations/google/callback
   ```

**2. Ativar a API do Google Calendar**

APIs e Serviços → Biblioteca → busca **Google Calendar API** → Ativar.

**3. Profissional conecta o próprio Google Calendar**

O profissional (ou dono) faz a autorização uma única vez:

```http
GET /api/integrations/google/connect
Authorization: Bearer <token-do-profissional>
```

A resposta é um redirect 302 para a tela de consentimento do Google. Após autorizar, o callback é processado automaticamente e o token OAuth é salvo. A partir daí, todo agendamento confirmado para aquele profissional cria um evento no Google Calendar e toda cancelamento ou remarcação cancela o evento anterior.

Conectar o Google também define a **fonte da agenda** do profissional. Sem Google conectado e sem a declaração de que usa somente a agenda interna (`PUT /api/professionals/{id}/agenda-source/internal`), o profissional não aparece no link público nem recebe agendamento pelo rodízio e pelo bot. Desconectar o Google sem declarar a agenda interna o deixa inelegível. Detalhes em [docs/contrato-fonte-agenda-whatsapp.md](docs/contrato-fonte-agenda-whatsapp.md).

**4. Verificar status da conexão**

```http
GET /api/integrations/google/status
Authorization: Bearer <token-do-profissional>
```

Retorna `{"connected": true}`.

**5. Desconectar**

```http
DELETE /api/integrations/google/disconnect
Authorization: Bearer <token-do-profissional>
```

## Endpoints

Autenticação por cookie de sessão HttpOnly (`agenda_session` da equipe, `agenda_customer_<slug>` do cliente) ou, durante a transição do front, por `Authorization: Bearer <token>`. Alteração feita por cookie exige `Origin` de `CORS_ORIGINS`/`FRONTEND_URL`. Contrato completo e ordem de migração do agenda-web: [docs/contrato-sessao-cookie.md](docs/contrato-sessao-cookie.md). Papéis: **OWNER** (dono), **MANAGER** (gerente), **PROFESSIONAL**, **CUSTOMER** (cliente do link público).

| Método e rota | Quem | O que faz |
|---|---|---|
| `POST /api/auth/signup` | aberto | Cadastra estabelecimento e dono |
| `POST /api/auth/login` · `GET /api/auth/me` | aberto · logado | Login · quem sou eu (inclui lista de vínculos) |
| `POST /api/auth/forgot-password` · `POST /api/auth/reset-password` | aberto | Solicita e aplica recuperação de senha |
| `POST /api/auth/switch-tenant` | logado | Troca o tenant ativo e recebe novo JWT |
| `POST /api/auth/managers` | dono | Cria usuário com papel MANAGER |
| `GET/PUT /api/tenant` | dono (PUT) | Dados do estabelecimento |
| `GET/PUT /api/tenant/business-hours` | dono (PUT) | Horário de funcionamento |
| `GET/PUT /api/tenant/reminder-rules` | dono (PUT) | Regras de lembrete (canal e antecedência) |
| `GET /api/catalog` · `POST /api/catalog/services` · `POST /api/catalog/combos` · `PUT /api/catalog/{id}` | dono/gerente (escrita) | Serviços e combos |
| `POST/GET /api/professionals` · `GET/PUT /api/professionals/{id}` | dono cria; profissional edita o próprio | Equipe, grade e intervalo |
| `GET/PUT /api/professionals/{id}/work-windows` | dono, gerente ou o próprio | Janela semanal de trabalho |
| `GET/POST /api/professionals/{id}/exceptions` · `DELETE .../{exceptionId}` | dono, gerente ou o próprio | Folgas e dias trabalhados em feriado |
| `GET/PUT /api/professionals/{id}/services` | dono, gerente ou o próprio | Duração e preço por serviço |
| `GET /api/appointments?from&to&professionalId` | dono, gerente, profissional | Agenda |
| `POST /api/appointments/{id}/complete` · `/no-show` · `/cancel` | dono, gerente, profissional | Conclui (com ou sem pagamento), marca falta, cancela |
| `PUT /api/appointments/{id}/payment` · `GET /api/appointments/{id}/payments` | confirmar: equipe; corrigir: dono/gerente | Confirma ou corrige o pagamento · histórico de versões |
| `PUT /api/professionals/{id}/commission` | dono | Percentual de comissão do profissional |
| `GET /api/finance/report?from&to&professionalId` | dono/gerente (todos); profissional (só o próprio) | Recebido, parte do profissional, parte da casa, ticket médio |
| `GET /api/finance/pending-payments?page&size&professionalId` | dono/gerente (todos); profissional (só os próprios) | Concluídos sem pagamento confirmado, com total e soma dos preços |
| `GET /api/customers` · `GET /{id}` · `POST /{id}/block` · `POST /{id}/unblock` | dono, gerente, profissional | Clientes e bloqueio |
| `GET /api/customers/{id}/summary` · `GET /api/customers/{id}/appointments` | dono, gerente, profissional (só os dele) | Ficha (visitas, faltas, gasto) e histórico do cliente |
| `GET /api/rotation` | dono, gerente | Fila do rodízio: ordem, contadores e quem é o próximo |
| `GET /api/customers/inactive?days&sort&includeNeverVisited&recontactDays` | dono, gerente, profissional (só quem atendeu) | Clientes sumidos para reativação |
| `POST /api/customers/{id}/reactivation/contact` · `PUT .../opt-out` · `GET /api/customers/{id}/reactivation` | dono, gerente, profissional (só quem atendeu) | Marca contatado · não quer ser chamado · situação |
| `GET /api/legal` | aberto | Termos, política e textos de consentimento vigentes (versão, data, texto ou URL) |
| `GET /api/legal/acceptance` · `POST /api/legal/acceptance` | dono | Situação e registro do aceite dos termos vigentes |
| `GET /api/customers/{id}/consents` · `PUT /api/customers/{id}/consents/marketing` | dono, gerente, profissional (só quem atendeu; registrar consentimento só dono/gerente) | Consentimentos do cliente |
| `GET /api/customers/{id}/export` | dono, gerente | Exportação dos dados do cliente em JSON |
| `POST /api/customers/{id}/anonymize` | dono | Exclusão por anonimização |
| `GET /api/audit?customerId&page&size` | dono | Trilha de auditoria LGPD |
| `GET /api/public/{slug}/me/consents` · `PUT .../me/consents/marketing` | cliente | Consentimentos do próprio cliente |
| `GET /api/notifications` · `POST /{id}/read` | dono, gerente, profissional | Sino do painel |
| `GET /api/public/{slug}` | aberto | Vitrine (cacheado no Redis) e `bookingEnabled` |
| `GET /api/public/{slug}/availability/calendar?itemId&professionalId&from&days` | aberto | Grade livre/ocupado, sem dados de clientes |
| `GET /api/tenant/readiness` | equipe | O que falta para liberar o link ([contrato](docs/contrato-link-publico.md)) |
| `GET /api/public/{slug}/availability?itemId&professionalId&at` | aberto | Horário livre? Sugestões |
| `POST /api/public/{slug}/appointments` | aberto | Reserva por 10 min e envia código |
| `POST /api/public/{slug}/appointments/{id}/confirm` | aberto | Confirma com o código; devolve token do cliente |
| `POST /api/public/{slug}/appointments/{id}/resend-code` | aberto | Reenvía o código de verificação |
| `POST /api/public/{slug}/me/code` · `/me/token` | aberto | Código e token para clientes que já existem |
| `GET /api/public/{slug}/me` | cliente | Está identificado neste estabelecimento? (401 se não) |
| `POST /api/public/{slug}/me/logout` | aberto | Encerra a sessão do cliente neste estabelecimento |
| `POST /api/auth/logout` | aberto | Encerra a sessão da equipe (apaga o cookie e invalida o token) |
| `GET /api/public/{slug}/me/appointments` | cliente | Meus agendamentos |
| `POST /api/public/{slug}/me/appointments/{id}/cancel` · `/reschedule` | cliente | Cancelar e remarcar |
| `GET /api/professionals/{id}/agenda-source` · `PUT/DELETE .../agenda-source/internal` | dono, gerente, o próprio profissional | Fonte da agenda: situação, declarar e revogar "uso somente a agenda interna" ([contrato](docs/contrato-fonte-agenda-whatsapp.md)) |
| `GET /api/integrations/whatsapp` | dono, gerente | Situação da conexão do WhatsApp e dados para abrir o Embedded Signup |
| `POST /api/integrations/whatsapp/connect` · `/reconnect` · `DELETE /api/integrations/whatsapp` | dono | Conecta com o código do Embedded Signup, reconecta e desconecta |
| `POST /api/integrations/whatsapp/manual` | dono, gerente | Piloto: importa ou substitui a conexão com o token da WABA do estabelecimento ([contrato](docs/contrato-whatsapp-importacao-manual.md)) |
| `GET /api/integrations/whatsapp/templates` · `POST .../templates/sync` | dono, gerente · dono | Situação e provisionamento dos templates na WABA do estabelecimento |
| `GET/POST /api/bot/whatsapp` | Meta | Webhook do WhatsApp (acha o estabelecimento pelo `phone_number_id` da conexão) |
| `GET /api/integrations/google/connect` | staff | Inicia OAuth do Google Calendar (redireciona para o Google) |
| `GET /api/integrations/google/callback` | aberto | Callback OAuth (chamado pelo Google após autorização) |
| `GET /api/integrations/google/status` | staff | Verifica se o Google Calendar está conectado |
| `DELETE /api/integrations/google/disconnect` | staff | Desconecta o Google Calendar |

Erros voltam como `{"error": "mensagem"}` com o status HTTP adequado.

O contrato completo de pagamento, comissão, financeiro e ficha do cliente (payloads, respostas e erros) está em
[docs/contrato-financeiro.md](docs/contrato-financeiro.md).

O contrato do rodízio e dos clientes sumidos está em
[docs/contrato-rodizio-reativacao.md](docs/contrato-rodizio-reativacao.md).

O contrato de LGPD (termos, consentimento, exportação, exclusão, auditoria e retenção) está em
[docs/contrato-lgpd.md](docs/contrato-lgpd.md).

## LGPD

- **Termos e privacidade versionados** em `GET /api/legal` (público). O dono aceita no cadastro; se a versão mudar,
  as rotas do painel respondem `428` para ele até aceitar de novo. O link público nunca é bloqueado.
- **Consentimento do cliente** em `customer_consents`: transacional (necessário para agendar) separado do de
  marketing (opcional). Sem marketing vigente o cliente aparece em sumidos como inelegível e não pode ser contatado.
  O opt-out de reativação revoga o marketing.
- **Exportação** (`GET /api/customers/{id}/export`, dono ou gerente) e **exclusão por anonimização**
  (`POST /api/customers/{id}/anonymize`, só o dono): o cadastro perde nome, telefone e e-mail, os agendamentos
  futuros são cancelados e pagamentos/comissão ficam preservados sem identificação.
- **Auditoria** em `audit_events` (aceite, consentimento, exportação, exclusão), imutável pela aplicação.
- Os textos em `src/main/resources/legal/` são **rascunhos que precisam de revisão jurídica**.

## Rodízio justo

- Cliente **sem profissional preferido** vai para o próximo da fila entre quem pode atender aquele serviço e horário.
  Cliente que **escolhe** profissional não passa pela fila e não conta.
- A fila fica em `rotation_queue` (uma linha por profissional). Ordem: menor `entry_credit + turns` (+ reservas pendentes);
  no empate, quem está há mais tempo sem receber. Quem não pode atender o horário é pulado sem perder o lugar.
- O contador só avança na **confirmação** e nunca volta: cancelar ou remarcar não devolve a vez.
  Auditoria: `turns` = quantidade de `appointments` do profissional com `rotation_counted_at` preenchido.
- Profissional novo ou reativado entra no nível de quem menos recebeu, no fim do empate.
- Cada escolha trava a fila do estabelecimento (advisory lock) até o fim da transação, e a constraint de
  sobreposição continua valendo: duas confirmações simultâneas não pegam a mesma vez nem o mesmo horário.

## Clientes sumidos

`GET /api/customers/inactive` lista quem não tem visita concluída há X dias (padrão 45), sem bloqueados, sem quem tem
agendamento futuro confirmado, sem quem pediu para não ser chamado e sem cliente excluído. Quem não tem consentimento
de marketing vem marcado `eligible: false`. A equipe marca "contatado" (quem/quando) e o cliente
some da lista por 30 dias. **Nenhuma mensagem é enviada automaticamente.**

## Veio/pagou, comissão e financeiro

- **Concluído não é pago.** Um atendimento `COMPLETED` só entra no financeiro quando tem pagamento confirmado
  (valor em centavos + forma). Sem isso fica **pendente**: é o caso da conclusão automática, que nunca inventa pagamento.
- **Comissão:** cada profissional tem um percentual (0 a 100, até 2 casas). Na confirmação do pagamento fica gravado o
  snapshot: valor pago, percentual, parte do profissional e parte da casa. Mudar o percentual depois não altera o passado.
- **Centavos:** tudo em inteiro. Parte do profissional arredonda para o centavo mais próximo; a casa fica com o resto.
- **Correção:** não edita o pagamento. A versão vigente é marcada como substituída e entra uma nova, com quem registrou
  e quando. O banco recusa `DELETE` e `UPDATE` de conteúdo em `appointment_payments`.
- **Nesta etapa a comissão é única por profissional**, sem percentual por serviço.

## Como a segurança funciona

- **Isolamento por estabelecimento no banco (RLS):** a aplicação conecta como `agenda_app`, que não é dono das tabelas.
  A cada conexão, o `TenantAwareDataSource` define `app.tenant_id` como variável **local à transação** (`set_config(..., true)`). Sem tenant, nenhuma linha é visível.
- **Senhas:** PBKDF2-HMAC-SHA256 com salt (210 mil iterações). **Tokens:** JWT HS256 (staff 12 h, cliente 2 h).
- **Código de verificação:** 6 dígitos, guardado só como hash, vale 10 min, máximo de 5 tentativas e 3 códigos por 10 min.
- **Conflito de horário:** garantido pelo banco (constraint de exclusão), mesmo com pedidos simultâneos.

## Limitações conhecidas do MVP (leia antes de ir para produção)

1. **WhatsApp:** mensagens enviadas pelo sistema fora da janela de 24 h (código, lembretes, aviso de bloqueio) exigem
   **templates aprovados pela Meta**. Hoje elas saem como texto livre, que só chega se o cliente falou com o número nas últimas 24 h.
2. **Dúvidas do bot:** respondidas por regras simples (preço, horário, endereço, contato). Para IA, crie outra implementação de `FaqAnswerer`.
3. **Jobs em segundo plano:** pensados para **uma** instância da API. Com várias, use um bloqueio distribuído (ShedLock).
4. **Limite de tentativas por IP** (login, cadastro, códigos) depende do Redis e do IP real: atrás de proxy, use o perfil `prod`.
5. **Autenticação própria** (JWT com JDK puro) para evitar dependências. Para algo maior, considere o Spring Security.
6. **Cobrança do sistema** (assinatura) e período de teste ainda não existem.
7. **Autônomo:** precisa de dois e-mails diferentes (um para o dono, outro para o profissional), porque o login é pelo e-mail.
8. **switch-tenant** suporta apenas um vínculo por usuário (MVP). Para múltiplos estabelecimentos, será necessária uma tabela `user_tenants`.

## Estrutura de pacotes

```
com.agenda_api
├── auth          cadastro, login, JWT, filtro de autenticação, gerentes
├── tenant        estabelecimento e horário de funcionamento
├── catalog       serviços e combos
├── professional  equipe, janelas, folgas, serviços por profissional
├── scheduling    motor de disponibilidade (puro, sem Spring) e feriados
├── appointment   agendamento, reserva, verificação, lembretes, jobs
├── booking       API pública do link de agendamento
├── customer      clientes, bloqueio e nível de faltas
├── notification  fila de envio, sino, WhatsApp e e-mail
├── bot           bot de WhatsApp e webhook
├── integration   tokens OAuth de integrações externas (Google Calendar)
├── whatsapp      conexão do WhatsApp por estabelecimento (Embedded Signup), templates e envio
└── common        erros, tenant (RLS), utilitários
```

## Banco de dados

As migrations ficam em `src/main/resources/db/migration`. Histórico:

| Migration | O que faz |
|---|---|
| V1 | Esquema base (tenants, users, professionals, catalog, appointments, notifications) |
| V2 | Grade do profissional (work_windows, schedule_exceptions, service_offers) |
| V3 | Suporte ao MVP (bot_sessions, verification_codes, reminder_rules, customer_blocks) |
| V4 | Campo `channel` em `reminder_rules` |
| V5 | Tokens de recuperação de senha (`password_reset_tokens`) |
| V6 | Função `find_login` retorna `name` |
| V7 | Papel MANAGER na constraint `users_role_check` |
| V8 | Tabela `integration_tokens` (OAuth por profissional/provedor) |
| V9 | Campo `google_event_id` em `appointments` |
| V15 | Fonte da agenda do profissional (`professional_agenda_declarations`) e WhatsApp por estabelecimento (`whatsapp_connections`, `whatsapp_templates`); o webhook passa a achar o estabelecimento pela conexão |
| V16 | Importação manual do WhatsApp: origem da conexão (`source`), quem importou e quando, situação da assinatura do webhook |

**Nunca edite uma migration já aplicada**: crie uma nova. O Flyway recusa a aplicação se uma migration antiga mudar.

Para abrir o banco como dono: `docker compose exec db psql -U agenda_owner -d agenda`.

## Parar e recomeçar

| Comando | Efeito |
|---|---|
| `docker compose stop` | Para os containers e mantém os dados |
| `docker compose down` | Remove os containers e mantém os dados |
| `docker compose down -v` | Remove tudo, **inclusive os dados do banco** |

## Problemas comuns

| Sintoma | Causa e solução |
|---|---|
| `Cannot connect to the Docker daemon` | O Docker Desktop está fechado. Abra e espere "Engine running". |
| `port is already allocated` (5432) | Há outro Postgres usando a porta. Pare-o, ou crie um `.env` com `DB_PORT=5433` e, no IntelliJ, defina `DB_URL=jdbc:postgresql://localhost:5433/agenda`. |
| `password authentication failed for user "agenda_app"` | O Flyway cria o usuário `agenda_app` e sincroniza a senha a cada inicialização, usando `DB_APP_PASSWORD`. Se ainda assim falhar, confira se `DB_APP_PASSWORD` e `DB_OWNER_PASSWORD` são os mesmos na aplicação e no banco, e se a senha não tem aspas simples. |
| A aplicação não inicia: `Schema-validation: missing column / wrong column type` | Uma entidade não bate com o banco. Cole a mensagem completa para corrigirmos. |
| `401 Não autenticado` | Falta o cookie de sessão ou o cabeçalho `Authorization: Bearer <token>`, ou a sessão expirou/foi encerrada. Faça login de novo. |
| `403 Origem não permitida` | Alteração autenticada por cookie sem `Origin`/`Referer` de `CORS_ORIGINS` ou `FRONTEND_URL`. No curl, mande `-H 'Origin: http://localhost:5173'` ou use Bearer. |
| `Horário indisponível` ao reservar | O horário precisa estar na grade do profissional, dentro da janela de trabalho, entre 1 h e 30 dias, e livre. Consulte antes `/availability`. |
| `Estabelecimento não encontrado` nas rotas públicas | O `slug` da URL não existe. Ele aparece na resposta do cadastro (`GET /api/tenant`). |

## Usando o Postgres que você já tem

1. Descubra as credenciais do seu container: `docker inspect NOME --format '{{range .Config.Env}}{{println .}}{{end}}' | grep POSTGRES`
2. Como superusuário, crie só o banco: `CREATE DATABASE agenda;`
3. No IntelliJ, em **Run → Edit Configurations → Environment variables**:
   `DB_URL=jdbc:postgresql://localhost:5432/agenda;DB_OWNER_USER=SEU_USUARIO;DB_OWNER_PASSWORD=SUA_SENHA`

O Flyway cria o usuário `agenda_app` e as permissões sozinho (callbacks `beforeMigrate` e `afterMigrate` em `db/migration`).
Por isso o usuário de `DB_OWNER_USER` precisa poder criar papéis (`CREATEROLE`), criar a extensão `btree_gist` e as tabelas.
