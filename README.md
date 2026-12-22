# agenda-api (backend do MVP)

API de agendamento automatizado para barbearias, salões de cabelo e manicure/pedicure.
Java 21 · Spring Boot 4 · PostgreSQL (Row Level Security por estabelecimento) · Flyway · Docker.

## O que o MVP faz

| Área | Funcionalidades |
|---|---|
| Estabelecimento | Cadastro self-service (cria o dono e devolve o token), logo e cores, endereço, telefone, horário de funcionamento (vitrine), antecedência mínima de cancelamento, horas para conclusão automática |
| Equipe | O dono cria profissionais; cada profissional define a própria janela de trabalho, grade (padrão 30 min), intervalo entre clientes, folgas e se trabalha em feriado; duração e preço de cada serviço e combo |
| Catálogo | Serviços e combos pré-configurados pelo dono |
| Disponibilidade | Horário pedido livre? Se não, sugere os 3 próximos **depois** do pedido; "qualquer disponível" (horário mais cedo, desempate por menos atendimentos no dia); profissional preferido tem prioridade por 7 dias; mínimo de 1 h e máximo de 30 dias; feriados nacionais sem expediente por padrão |
| Link público | Vitrine, busca de horário, **reserva de 10 min** + código por WhatsApp, confirmação, área do cliente (ver, cancelar, remarcar), limite de 2 agendamentos ativos |
| Painel | Agenda por período, concluir, marcar falta, cancelar (o cliente recebe sugestão de novo horário), clientes com **nível de faltas**, bloquear e desbloquear (o cliente é avisado) |
| Notificações | Sino do painel, e-mail e WhatsApp para a equipe; lembretes ao cliente nos horários que o dono configurar |
| Bot de WhatsApp | Menus para agendar, ver, cancelar e remarcar; dúvidas (preços, horário, endereço) |
| Em segundo plano | Expira reservas, conclui atendimentos esquecidos, enfileira lembretes, envia notificações |

## Pré-requisitos

- Docker Desktop aberto, com **"Engine running"** (o login é opcional)
- Java 21 e o IntelliJ IDEA
- Maven: use o wrapper do seu projeto (`mvnw`, `mvnw.cmd` e a pasta `.mvn/`, que **não vêm neste zip**) ou o Maven do próprio IntelliJ

## Como rodar (dia a dia: banco no Docker, aplicação no IntelliJ)

Você **não precisa conhecer nenhuma credencial existente**: o Compose cria um Postgres novo, exclusivo deste projeto.
Os valores padrão de desenvolvimento (já são os padrões do `application.yaml`, então não precisa configurar nada):

| O quê | Usuário | Senha |
|---|---|---|
| Dono do banco (usado pelo Flyway) | `agenda_owner` | `agenda_owner` |
| Usuário da aplicação (sujeito ao RLS) | `agenda_app` | `agenda_app` |

**1. Suba só o banco**

```bash
docker compose up -d db
docker compose ps
```

Espere `STATUS` mostrar `healthy`.

**2. Rode a aplicação**: no IntelliJ, clique no ▶ de `AgendaApiApplication`.
No log, procure `Successfully applied 3 migrations` (ou `Schema ... is up to date` se já tiverem sido aplicadas).

**3. Confira que subiu**

```bash
curl localhost:8080/actuator/health
```

Deve responder `{"status":"UP"}`.

**4. Teste o fluxo completo**: abra o arquivo `requests.http` no IntelliJ e rode as requisições de cima para baixo
(cadastro, profissional, serviços, horários, reserva pública, confirmação, agenda, bloqueio, bot).
Ele guarda os tokens e ids sozinho. **Ajuste a variável `@at`** no topo para uma data útil, entre 1 hora e 30 dias a partir de hoje.

> O WhatsApp é **simulado** enquanto `WHATSAPP_TOKEN` estiver vazio: o código de verificação, os lembretes e as
> respostas do bot aparecem no **log da aplicação**, em linhas `[WhatsApp simulado]`. É de lá que você copia o código no passo 17.

## Rodando tudo no Docker (banco e API)

```bash
docker compose up --build
```

A API sobe em `http://localhost:8080`. Na primeira vez, o build baixa as dependências e demora.

## Testes

```bash
./mvnw test
```

`MigrationConstraintsTest` usa Testcontainers e **precisa do Docker aberto**. Os demais não.

## Configuração (variáveis de ambiente)

| Variável | Padrão | Para quê |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/agenda` | Conexão com o banco |
| `DB_APP_USER` / `DB_APP_PASSWORD` | `agenda_app` / `agenda_app` | Usuário da aplicação (RLS) |
| `DB_OWNER_USER` / `DB_OWNER_PASSWORD` | `agenda_owner` / `agenda_owner` | Usuário que roda as migrations |
| `JWT_SECRET` | valor de desenvolvimento | Assinatura dos tokens. **Troque em produção** (32+ caracteres) |
| `CORS_ORIGINS` | `http://localhost:5173,http://localhost:3000` | Origens do frontend liberadas |
| `WHATSAPP_TOKEN` | vazio | Token da WhatsApp Cloud API. Vazio = simulado no log |
| `WHATSAPP_VERIFY_TOKEN` | `dev-verify-token` | Token de verificação do webhook |
| `WHATSAPP_APP_SECRET` | vazio | Segredo do app Meta. Se definido, a assinatura do webhook é exigida |
| `WHATSAPP_API_VERSION` | `v21.0` | Versão da Graph API |

## Endpoints

Autenticação por `Authorization: Bearer <token>`. Papéis: **OWNER** (dono), **PROFESSIONAL**, **CUSTOMER** (cliente do link público).

| Método e rota | Quem | O que faz |
|---|---|---|
| `POST /api/auth/signup` | aberto | Cadastra estabelecimento e dono |
| `POST /api/auth/login` · `GET /api/auth/me` | aberto · logado | Login · quem sou eu |
| `GET/PUT /api/tenant` | dono (PUT) | Dados do estabelecimento |
| `GET/PUT /api/tenant/business-hours` | dono (PUT) | Horário de funcionamento |
| `GET /api/catalog` · `POST /api/catalog/services` · `POST /api/catalog/combos` · `PUT /api/catalog/{id}` | dono (escrita) | Serviços e combos |
| `POST/GET /api/professionals` · `GET/PUT /api/professionals/{id}` | dono cria; profissional edita o próprio | Equipe, grade e intervalo |
| `GET/PUT /api/professionals/{id}/work-windows` | dono ou o próprio | Janela semanal de trabalho |
| `GET/POST /api/professionals/{id}/exceptions` · `DELETE .../{exceptionId}` | dono ou o próprio | Folgas e dias trabalhados em feriado |
| `GET/PUT /api/professionals/{id}/services` | dono ou o próprio | Duração e preço por serviço |
| `GET /api/appointments?from&to&professionalId` | dono, profissional | Agenda |
| `POST /api/appointments/{id}/complete` · `/no-show` · `/cancel` | dono, profissional | Conclui, marca falta, cancela |
| `GET /api/customers` · `GET /{id}` · `POST /{id}/block` · `POST /{id}/unblock` | dono, profissional | Clientes e bloqueio |
| `GET /api/notifications` · `POST /{id}/read` | dono, profissional | Sino do painel |
| `GET /api/public/{slug}` | aberto | Vitrine |
| `GET /api/public/{slug}/availability?itemId&professionalId&at` | aberto | Horário livre? Sugestões |
| `POST /api/public/{slug}/appointments` | aberto | Reserva por 10 min e envia código |
| `POST /api/public/{slug}/appointments/{id}/confirm` | aberto | Confirma com o código; devolve token do cliente |
| `POST /api/public/{slug}/me/code` · `/me/token` | aberto | Código e token para clientes que já existem |
| `GET /api/public/{slug}/me/appointments` | cliente | Meus agendamentos |
| `POST /api/public/{slug}/me/appointments/{id}/cancel` · `/reschedule` | cliente | Cancelar e remarcar |
| `GET/POST /api/bot/whatsapp` | Meta | Webhook do WhatsApp |

Erros voltam como `{"error": "mensagem"}` com o status HTTP adequado.

## Como a segurança funciona

- **Isolamento por estabelecimento no banco (RLS):** a aplicação conecta como `agenda_app`, que não é dono das tabelas.
  A cada conexão, o `TenantAwareDataSource` define `app.tenant_id` a partir do token. Sem tenant, nenhuma linha é visível.
- **Senhas:** PBKDF2-HMAC-SHA256 com salt (210 mil iterações). **Tokens:** JWT HS256 (staff 12 h, cliente 2 h).
- **Código de verificação:** 6 dígitos, guardado só como hash, vale 10 min, máximo de 5 tentativas e 3 códigos por 10 min.
- **Conflito de horário:** garantido pelo banco (constraint de exclusão), mesmo com pedidos simultâneos.

## Limitações conhecidas do MVP (leia antes de ir para produção)

1. **WhatsApp:** mensagens enviadas pelo sistema fora da janela de 24 h (código, lembretes, aviso de bloqueio) exigem
   **templates aprovados pela Meta**. Hoje elas saem como texto livre, que só chega se o cliente falou com o número nas últimas 24 h.
2. **Dúvidas do bot:** respondidas por regras simples (preço, horário, endereço, contato). Para IA, crie outra implementação de `FaqAnswerer`.
3. **E-mail:** só simulado no log (`LoggingEmailSender`). Falta uma implementação SMTP.
4. **Jobs em segundo plano:** pensados para **uma** instância da API. Com várias, use um bloqueio distribuído (ShedLock).
5. **Sem limite de tentativas de login** e sem recuperação de senha.
6. **Autenticação própria** (JWT com JDK puro) para evitar dependências. Para algo maior, considere o Spring Security.
7. **Cobrança do sistema** (assinatura) e período de teste ainda não existem.
8. **Autônomo:** precisa de dois e-mails diferentes (um para o dono, outro para o profissional), porque o login é pelo e-mail.

## Estrutura de pacotes

```
com.agenda_api
├── auth          cadastro, login, JWT, filtro de autenticação
├── tenant        estabelecimento e horário de funcionamento
├── catalog       serviços e combos
├── professional  equipe, janelas, folgas, serviços por profissional
├── scheduling    motor de disponibilidade (puro, sem Spring) e feriados
├── appointment   agendamento, reserva, verificação, lembretes, jobs
├── booking       API pública do link de agendamento
├── customer      clientes, bloqueio e nível de faltas
├── notification  fila de envio, sino, WhatsApp e e-mail
├── bot           bot de WhatsApp e webhook
└── common        erros, tenant (RLS), utilitários
```

## Banco de dados

As migrations ficam em `src/main/resources/db/migration` (`V1` esquema, `V2` grade do profissional, `V3` suporte ao MVP).
**Nunca edite uma migration já aplicada**: crie uma nova (`V4__...sql`). O Flyway recusa a aplicação se uma migration antiga mudar.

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
| `401 Não autenticado` | Falta o cabeçalho `Authorization: Bearer <token>`, ou o token expirou. Faça login de novo. |
| `Horário indisponível` ao reservar | O horário precisa estar na grade do profissional, dentro da janela de trabalho, entre 1 h e 30 dias, e livre. Consulte antes `/availability`. |
| `Estabelecimento não encontrado` nas rotas públicas | O `slug` da URL não existe. Ele aparece na resposta do cadastro (`GET /api/tenant`). |

## Usando o Postgres que você já tem

1. Descubra as credenciais do seu container: `docker inspect NOME --format '{{range .Config.Env}}{{println .}}{{end}}' | grep POSTGRES`
2. Como superusuário, crie só o banco: `CREATE DATABASE agenda;`
3. No IntelliJ, em **Run → Edit Configurations → Environment variables**:
   `DB_URL=jdbc:postgresql://localhost:5432/agenda;DB_OWNER_USER=SEU_USUARIO;DB_OWNER_PASSWORD=SUA_SENHA`

O Flyway cria o usuário `agenda_app` e as permissões sozinho (callbacks `beforeMigrate` e `afterMigrate` em `db/migration`).
Por isso o usuário de `DB_OWNER_USER` precisa poder criar papéis (`CREATEROLE`), criar a extensão `btree_gist` e as tabelas.
O Redis não é usado no MVP.
