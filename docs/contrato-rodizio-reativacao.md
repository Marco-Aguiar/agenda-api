# Contrato da API: rodízio justo e clientes sumidos

Para o agenda-web. Vale a partir da migration `V13`. Convenções de sempre:

- `Authorization: Bearer <token>` da equipe (OWNER, MANAGER ou PROFESSIONAL), salvo nas rotas públicas.
- Instantes em ISO-8601 UTC. Dinheiro em centavos inteiros.
- Todo erro volta como `{"error":"mensagem pronta para mostrar"}`.
- Erros comuns a todas as rotas: `401` sem token ou token inválido; `403` papel sem permissão;
  `404` recurso inexistente **ou de outro estabelecimento**.

## O que mudou em contratos existentes

Nenhuma rota, campo ou payload foi removido ou renomeado.

| Onde | Mudança |
|---|---|
| `AppointmentView` | campo novo `viaRotation` (boolean): o cliente não escolheu profissional e o rodízio definiu quem atende |
| Qualquer agendamento **sem** `professionalId` | quem atende passa a ser o próximo da fila do rodízio entre os livres naquele horário (antes: quem tinha menos atendimentos no dia) |
| `GET /api/public/{slug}/availability` sem `professionalId` | o `professionalId`/`professionalName` de `exact` e `suggestions` passa a ser a **previsão** do rodízio (ver abaixo) |
| Bot do WhatsApp, opção "qualquer profissional" | a lista de horários não mostra mais nome de profissional; o nome vem na mensagem de confirmação |

---

# Parte 1 — Rodízio

## Regras (para a tela explicar ao usuário)

1. **Cliente que escolhe profissional** vê só os horários dele, não passa pela fila e **não conta** no rodízio.
2. **Cliente sem preferência** vai para o próximo da fila entre os profissionais **elegíveis no horário**:
   ativo, atende o serviço, tem expediente naquele dia/hora, sem folga e sem outro agendamento no horário.
3. Quem não pode atender aquele horário é **pulado sem perder o lugar**: continua sendo o próximo no horário seguinte.
4. A vez só **conta quando o agendamento é confirmado**. Reserva não confirmada (link público, 10 minutos) não conta.
5. **Cancelar ou remarcar não devolve a vez.**
6. Se ninguém elegível está livre no horário, a resposta é a indisponibilidade de sempre (`409` com sugestão de próximo horário).

Ordem da fila: menor `entryCredit + turns + pendingHolds` primeiro; no empate, quem está há mais tempo sem
receber (`lastTurnAt` mais antigo; nunca recebeu vem antes).

**Profissional novo ou reativado** entra no nível de quem menos recebeu entre os ativos (`entryCredit`
registra essa diferença) e atrás de quem está empatado nesse nível. Assim não recebe uma sequência de
clientes para "alcançar" os colegas, nem fica para trás. **Desativado** sai da elegibilidade; a linha e os
contadores dele continuam na fila, marcados `active: false`.

## Onde o rodízio atua

| Canal | Sem preferência quando | Conta a vez |
|---|---|---|
| Link público `POST /api/public/{slug}/appointments` | `professionalId` ausente/nulo | ao confirmar o código (`/confirm`); cliente já autenticado: na hora |
| Painel `POST /api/appointments/manual` | `professionalId` ausente/nulo, por dono ou gerente | na hora |
| Remarcação (painel e cliente) | `anyProfessional: true` | na hora (a vez do agendamento antigo não é devolvida) |
| Bot do WhatsApp | cliente responde "qualquer" | na hora |

Profissional logado que agenda pelo painel sempre agenda para si: é escolha específica, não conta.

### Link público: o que é previsão e o que é definitivo

- `GET /api/public/{slug}/availability` sem `professionalId`: o profissional em cada horário é quem o
  rodízio escolheria **agora**. É previsão; outra pessoa pode agendar antes. Sugestão para a tela:
  não destacar o nome nesse passo ("profissional definido ao reservar").
- `POST /api/public/{slug}/appointments` sem `professionalId`: o `professionalId` da resposta é
  **definitivo**. O horário daquele profissional fica reservado e é ele quem atende se o cliente confirmar.
  Enquanto a reserva está pendente ela vale como vez provisória (`pendingHolds`), para duas reservas
  seguidas não caírem no mesmo profissional.
- Confirmação: o contador avança na mesma transação que confirma o agendamento.

## `GET /api/rotation`

Fila atual. **Dono e gerente.** Profissional recebe `403 Sem permissão para esta ação`.

Resposta `200`: ativos na ordem do rodízio, depois os inativos.

```json
[
  { "position": 1, "professionalId": "…", "professionalName": "Ana", "active": true,
    "turns": 3, "entryCredit": 0, "pendingHolds": 0,
    "lastTurnAt": "2027-01-10T15:31:40Z", "next": true, "eligible": true },
  { "position": 2, "professionalId": "…", "professionalName": "Novo", "active": true,
    "turns": 0, "entryCredit": 3, "pendingHolds": 1, "lastTurnAt": "2027-01-11T12:00:00Z", "next": false, "eligible": true },
  { "position": 3, "professionalId": "…", "professionalName": "Caio", "active": false,
    "turns": 7, "entryCredit": 0, "pendingHolds": 0, "lastTurnAt": "2026-12-01T18:00:00Z", "next": false, "eligible": true }
]
```

| Campo | Significado |
|---|---|
| `position` | lugar na fila (1 = próximo) |
| `turns` | agendamentos confirmados via rodízio; nunca diminui |
| `entryCredit` | crédito dado ao entrar/voltar para nivelar com quem menos recebeu; não é atendimento |
| `pendingHolds` | reservas de rodízio aguardando confirmação (vez provisória) |
| `lastTurnAt` | última vez que recebeu pela fila, ou quando entrou/voltou; `null` = nunca |
| `next` | `true` só no primeiro que recebe (ativo e com fonte da agenda) |
| `eligible` | `false` = sem fonte da agenda definida: fica no fim da fila e o rodízio nunca o escolhe ([contrato](contrato-fonte-agenda-whatsapp.md)) |

`next` é o próximo da fila em geral. Quem recebe de fato um agendamento depende do serviço e do horário
pedidos (o próximo pode não atender aquele serviço ou estar ocupado).

Não há rota para editar a fila ou zerar contadores nesta etapa.

---

# Parte 2 — Clientes sumidos (reativação)

Nada é enviado ao cliente por estas rotas. A lista serve para a equipe chamar por conta própria e registrar.

Permissão em todas: dono e gerente veem todos os clientes. O profissional só vê/altera cliente que já
atendeu (`403 Este cliente não é seu`), como na ficha do cliente.

## `GET /api/customers/inactive`

| Parâmetro | Padrão | Significado |
|---|---|---|
| `days` | `45` | sem visita concluída há mais de X dias (1 a 3650) |
| `includeNeverVisited` | `false` | inclui quem nunca teve visita concluída e foi cadastrado há mais de X dias |
| `sort` | `days` | `days`: mais tempo sem vir primeiro · `spent`: maior gasto confirmado primeiro |
| `recontactDays` | `30` | esconde quem foi contatado nos últimos N dias (0 a 365; `0` mostra todos) |
| `page`, `size` | `0`, `20` | paginação (`size` máximo 100) |

Por que 45 dias: o ciclo normal de corte é de 3 a 5 semanas; 45 dias já é fora do ciclo.
Prazo mínimo sugerido entre contatos com o mesmo cliente: **30 dias** (é o padrão de `recontactDays`).

**Nunca aparecem:** cliente que pediu para não ser chamado (opt-out), cliente bloqueado, cliente com
agendamento futuro confirmado. Telefone inválido não existe na base: o banco só aceita celular em
formato internacional (`+5511999990000`).

"Visita" é agendamento `COMPLETED`. Falta e cancelamento não contam como visita.

Resposta `200`:

```json
[
  { "customerId": "…", "name": "João Silva", "phone": "+5511999990001",
    "neverVisited": false, "lastVisitAt": "2026-11-01T15:00:00Z", "daysSinceLastVisit": 60,
    "customerSince": "2026-03-10T12:00:00Z",
    "completedVisits": 3, "totalSpentCents": 9000,
    "topService": { "serviceId": "…", "serviceName": "Corte" },
    "lastContactedAt": null, "lastContactedByName": null }
]
```

| Campo | Observação |
|---|---|
| `phone` | completo, como a equipe já vê hoje na lista de clientes |
| `neverVisited` | `true`: nunca veio. `lastVisitAt` e `daysSinceLastVisit` vêm `null`; use `customerSince` |
| `lastVisitAt`, `daysSinceLastVisit` | última visita concluída **no estabelecimento** (com qualquer profissional) |
| `completedVisits`, `totalSpentCents`, `topService` | para dono/gerente, de todos; **para o profissional logado, só dos atendimentos dele** |
| `totalSpentCents` | só pagamento confirmado |
| `topService` | serviço mais feito; `null` se não há visita concluída |
| `lastContactedAt`, `lastContactedByName` | último contato de reativação, se houver |

Um cliente que continua vindo com outro profissional **não** aparece como sumido para ninguém.

| Erro | Mensagem |
|---|---|
| `400` | `Informe 'days' entre 1 e 3650` · `Informe 'recontactDays' entre 0 e 365` · `Ordenação inválida. Use sort=days ou sort=spent` · `Requisição inválida` (parâmetro não numérico) |

## `POST /api/customers/{id}/reactivation/contact`

Marca que o usuário logado chamou o cliente agora. Corpo opcional:

```json
{ "note": "Chamei no WhatsApp, vai ver a agenda" }
```

Resposta `201`:

```json
{ "id": "…", "contactedAt": "2027-01-10T15:31:40Z", "contactedBy": "…",
  "contactedByName": "Ana", "note": "Chamei no WhatsApp, vai ver a agenda" }
```

O cliente sai da lista de sumidos por `recontactDays`. Cada contato fica no histórico.

| Erro | Mensagem |
|---|---|
| `400` | `A observação aceita no máximo 500 caracteres` |
| `409` | `Este cliente pediu para não ser chamado` |

## `PUT /api/customers/{id}/reactivation/opt-out`

```json
{ "optOut": true }
```

- `true`: registra que o cliente pediu para não ser chamado. Qualquer um da equipe que vê o cliente.
- `false`: libera de novo. **Só dono ou gerente.**

Resposta `200`: o mesmo objeto de `GET .../reactivation` (abaixo).

| Erro | Mensagem |
|---|---|
| `400` | `Informe optOut (true ou false)` |
| `403` | `Só o dono ou o gerente pode liberar um cliente que pediu para não ser chamado` |

## `GET /api/customers/{id}/reactivation`

Situação de reativação do cliente, para a ficha.

```json
{ "customerId": "…", "optOut": false, "optOutAt": null, "optOutByName": null,
  "lastContactAt": "2027-01-10T15:31:40Z",
  "contacts": [
    { "id": "…", "contactedAt": "2027-01-10T15:31:40Z", "contactedBy": "…",
      "contactedByName": "Ana", "note": null }
  ] }
```

`contacts` vem do mais recente para o mais antigo.

**Na ficha do cliente**, chame este endpoint junto com `/summary` (que não traz estes dados):

- `optOut`, `optOutAt`, `optOutByName` (quem marcou) e `lastContactAt` (nulo se nunca foi contatado).
- Para alternar, use o `PUT .../opt-out`, que devolve este mesmo objeto. Esconda o "desfazer" para o profissional
  (a API responde `403`).
- Cliente que o profissional nunca atendeu responde `403`.
