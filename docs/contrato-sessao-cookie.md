# Contrato da API: sessão por cookie HttpOnly

Para o agenda-web. O token de sessão sai do `localStorage` e passa a viver em cookie que o JavaScript
não lê. **O front atual continua funcionando sem mudar nada**: o `Authorization: Bearer` segue aceito
e as respostas ainda trazem `token`. Nenhuma rota, campo ou payload foi removido.

Convenções de sempre: erro volta como `{"error":"mensagem pronta para mostrar"}`.

## Cookies

| Cookie | Quem | Gravado em | Validade |
|---|---|---|---|
| `agenda_session` | equipe (OWNER, MANAGER, PROFESSIONAL) | `signup`, `login`, `switch-tenant` | 12 h |
| `agenda_customer_<slug>` | cliente do link público, um por estabelecimento | `confirm`, `me/token` e `appointments` quando já volta `confirmed: true` | 2 h |

Atributos dos dois: `HttpOnly; SameSite=Lax; Path=/api`, mais `Secure` em produção (obrigatório: a API
não sobe no perfil `prod` sem ele). Em desenvolvimento local por http o `Secure` fica desligado
(`agenda.session.cookie-secure: false`).

- A validade é fixa a partir do login, como já era com o token: não renova a cada requisição.
  No fim das 12 h (ou 2 h) a API responde `401` e o front manda para o login.
- O front não lê, não grava e não apaga esses cookies. O navegador envia sozinho em toda chamada
  same-origin a `/api/...`. Com `fetch`, o padrão `credentials: "same-origin"` já basta; com axios, nada a configurar.
- Há um único cookie de equipe por navegador: trocar de estabelecimento substitui a sessão em todas as abas.

## Como a API escolhe a credencial

1. Se vier `Authorization: Bearer ...`, vale **só** ele (o cookie é ignorado nessa requisição).
2. Sem Bearer, em `/api/public/{slug}/...` vale só o cookie `agenda_customer_<slug>` daquele slug.
3. Sem Bearer, nas demais rotas protegidas vale só `agenda_session`.
4. `signup`, `login`, `logout`, `forgot-password` e `reset-password` não autenticam por cookie
   (um cookie antigo não atrapalha um novo login).

Consequências: o cookie do cliente de um estabelecimento não é lido em outro; o cookie da equipe não
identifica cliente nas rotas públicas; cookie de cliente não abre o painel.

## Proteção CSRF (só para sessão por cookie)

Toda requisição `POST`, `PUT`, `PATCH` ou `DELETE` autenticada **por cookie** precisa vir com `Origin`
(ou, na falta, `Referer`) de uma origem nossa: a lista de `CORS_ORIGINS` mais o `FRONTEND_URL`.
O navegador manda `Origin` sozinho nesses métodos; o front não precisa fazer nada, nem enviar token CSRF.

- Origem ausente ou estranha: `403 {"error":"Origem não permitida"}`.
  (Origem estranha pode ser barrada antes pelo filtro de CORS, com `403` e corpo de texto `Invalid CORS request`.
  Trate qualquer `403` nesses casos como bloqueio, sem depender do corpo.)
- `GET` não é checado, e por isso nenhuma rota `GET` altera dados.
- Requisição com `Authorization: Bearer` nunca passa por essa checagem.

## Rotas

### Equipe

| Rota | Mudança | Resposta |
|---|---|---|
| `POST /api/auth/signup` | passa a gravar `agenda_session` | `201` igual a antes: `{token,userId,tenantId,role,name}` |
| `POST /api/auth/login` | passa a gravar `agenda_session` | `200` igual a antes |
| `POST /api/auth/switch-tenant` `{tenantId}` | passa a substituir `agenda_session` | `200 {token}`; `403` se o usuário não tem acesso (cookie não muda) |
| `GET /api/auth/me` | sem mudança; é a rota para saber se há sessão | `200 {userId,tenantId,role,name,email,professionalId,tenants[]}` (sem token); `401 {"error":"Não autenticado"}` sem sessão; `401 {"error":"Acesso revogado"}` se o usuário foi desativado |
| `POST /api/auth/logout` | **nova** | `204` sempre (com ou sem sessão); apaga o cookie e invalida o token no servidor |

`logout` é só `POST` (`GET` devolve `401`/`405`, nunca encerra a sessão). O token invalidado deixa de valer
também como Bearer, então quem o copiou antes do logout não entra mais.

### Cliente do link público

| Rota | Mudança | Resposta |
|---|---|---|
| `POST /api/public/{slug}/appointments/{id}/confirm` | passa a gravar `agenda_customer_<slug>` | `200 {token,appointment}` igual a antes |
| `POST /api/public/{slug}/me/token` | passa a gravar `agenda_customer_<slug>` | `200 {token}` igual a antes |
| `POST /api/public/{slug}/appointments` | com cliente já identificado (`confirmed: true`), renova o cookie | `201` igual a antes (`customerToken` continua no corpo) |
| `GET /api/public/{slug}/me` | **nova**: o cliente está identificado neste estabelecimento? | `200 {customerId,name}`; `401 {"error":"Não autenticado"}` se não; `403 {"error":"Token de outro estabelecimento"}` com credencial de outro |
| `POST /api/public/{slug}/me/logout` | **nova** | `204` sempre; apaga o cookie deste estabelecimento e invalida o token |
| `GET /me/appointments`, `POST .../cancel`, `POST .../reschedule` | passam a aceitar o cookie | sem mudança |

### O campo `token` nas respostas

`token` (e `customerToken` no hold) continua vindo **só por compatibilidade** com o front atual.
O front novo deve **ignorar e não persistir** esses campos (nem `localStorage`, nem `sessionStorage`, nem estado global).
Eles serão removidos quando o front antigo sair do ar; não crie dependência nova deles.

## Erros

| Status | Corpo | Quando |
|---|---|---|
| `401` | `{"error":"Não autenticado"}` | sem credencial, cookie/token expirado, inválido ou encerrado por logout |
| `401` | `{"error":"Acesso revogado"}` | profissional/gerente desativado, ou papel/estabelecimento mudou (vale na hora, por cookie ou Bearer) |
| `403` | `{"error":"Origem não permitida"}` | alteração por cookie sem `Origin`/`Referer` nosso |
| `403` | `{"error":"Token de outro estabelecimento"}` | credencial de um estabelecimento usada no link público de outro |
| `403` | `{"error":"Sem acesso a este estabelecimento"}` | `switch-tenant` para onde o usuário não tem conta |

Em qualquer `401` o front limpa o estado de usuário em memória e manda para o login (equipe) ou para a
identificação por celular (cliente). Não precisa chamar `logout` nesse caso.

## Ordem de migração do front

Cada passo pode ir para produção sozinho; a API aceita os dois modos ao mesmo tempo.

1. **Publicar esta versão da API.** O front atual segue com Bearer; os cookies já passam a ser gravados.
2. **Sessão pelo servidor.** Ao abrir o painel, chamar `GET /api/auth/me` para decidir logado/deslogado,
   em vez de olhar o `localStorage`. No link público, `GET /api/public/{slug}/me`.
3. **Parar de enviar `Authorization`.** Remover o cabeçalho das chamadas (equipe e cliente). Daqui em diante
   quem autentica é o cookie; confirme que as chamadas são same-origin (`/api/...` pelo proxy).
4. **Parar de guardar token.** Não ler mais `token`/`customerToken` das respostas e, uma vez, apagar as chaves
   antigas do `localStorage` de quem já estava logado.
5. **Logout de verdade.** Botão "Sair" chama `POST /api/auth/logout` (cliente: `POST /api/public/{slug}/me/logout`)
   e só depois limpa o estado e redireciona.
6. **Troca de estabelecimento.** Depois do `switch-tenant`, recarregar os dados com `GET /api/auth/me`; se houver
   outras abas abertas, elas já estão no novo estabelecimento e precisam recarregar também.
7. Quando não houver mais front antigo em uso (12 h depois do passo 4 bastam), avisar o backend para remover
   `token` das respostas e, se quiser, desligar o Bearer.

Atenção no passo 3: enquanto o front ainda mandar um Bearer velho do `localStorage`, é ele que vale, mesmo
com cookie bom. Por isso os passos 3 e 4 devem ir juntos ou nessa ordem.

## Para testar à mão

```bash
# login grava o cookie
curl -i -c jar.txt -H 'Content-Type: application/json' \
  -d '{"email":"dono@exemplo.com","password":"..."}' http://localhost:8080/api/auth/login
# só com o cookie
curl -b jar.txt http://localhost:8080/api/auth/me
# alteração por cookie precisa de Origin
curl -i -b jar.txt -X POST -H 'Origin: http://localhost:5173' http://localhost:8080/api/auth/logout
```
