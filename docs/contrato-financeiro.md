# Contrato da API: veio/pagou, comissão, financeiro e ficha do cliente

Para o agenda-web. Vale a partir da migration `V12`. Convenções de sempre:

- `Authorization: Bearer <token>` da equipe (OWNER, MANAGER ou PROFESSIONAL).
- **Dinheiro é sempre inteiro em centavos** (`4550` = R$ 45,50). A API recusa valor com casas decimais.
- Percentual de comissão é número de 0 a 100 com até 2 casas (`40`, `33.33`).
- Datas de período: `AAAA-MM-DD` no fuso do estabelecimento, início e fim inclusive. Instantes: ISO-8601 UTC.
- Todo erro volta como `{"error":"mensagem pronta para mostrar"}`.
- Erros comuns a todas as rotas: `401` sem token ou token inválido; `403` papel sem permissão;
  `404` recurso inexistente **ou de outro estabelecimento**.

## O que mudou em contratos existentes

Nada foi removido nem renomeado. Só campos novos:

| Onde | Campo novo | Observação |
|---|---|---|
| `AppointmentView` (agenda, manual, complete, no-show, cancel...) | `paymentStatus`, `paidCents`, `paymentMethod` | ver abaixo |
| `ProfessionalView` | `commissionPercent` | `0` até o dono configurar |
| `POST /api/appointments/{id}/complete` | corpo opcional | sem corpo continua funcionando |
| `POST /api/appointments/{id}/no-show` | aceita também concluído **pendente** | antes só confirmado |

### Campos de pagamento no `AppointmentView`

| Campo | Tipo | Valor |
|---|---|---|
| `paymentStatus` | `"PENDING"` \| `"PAID"` \| `null` | `null` se o status não é `COMPLETED` |
| `paidCents` | inteiro \| `null` | só quando `PAID` (pode ser `0`: cortesia) |
| `paymentMethod` | `"CASH"` \| `"PIX"` \| `"CREDIT_CARD"` \| `"DEBIT_CARD"` \| `"OTHER"` \| `null` | só quando `PAID` |

`COMPLETED` + `PENDING` significa "falta confirmar se o cliente veio e quanto pagou". É o estado de quem foi
concluído automaticamente pelo sistema, concluído sem informar pagamento, ou concluído antes desta versão.
`priceCents` continua sendo o preço do serviço; `paidCents` é o que entrou de fato.

Formas de pagamento para a tela: `CASH` dinheiro, `PIX` Pix, `CREDIT_CARD` cartão de crédito,
`DEBIT_CARD` cartão de débito, `OTHER` outro.

## 1. Concluir atendimento

`POST /api/appointments/{id}/complete` — dono, gerente, ou o profissional do agendamento.

Corpo (opcional):

```json
{ "attended": true, "paidCents": 4550, "paymentMethod": "PIX" }
```

| Envio | Resultado |
|---|---|
| `paidCents` + `paymentMethod` | `COMPLETED`, `paymentStatus: "PAID"`, comissão gravada |
| sem corpo, `{}` ou só `{"attended":true}` | `COMPLETED`, `paymentStatus: "PENDING"` |
| `{"attended": false}` | `NO_SHOW` (falta, igual a `/no-show`), sem pagamento |

Resposta `200`: `AppointmentView`.

| Erro | Mensagem |
|---|---|
| `400` | `Informe o valor pago em centavos` · `O valor pago não pode ser negativo` · `O valor pago deve ser informado em centavos inteiros` · `Valor pago acima do limite de R$ 100.000,00` |
| `400` | `Forma de pagamento inválida. Use CASH, PIX, CREDIT_CARD, DEBIT_CARD ou OTHER` |
| `400` | `Falta não tem pagamento. Envie só attended=false` |
| `400` | `O atendimento ainda não começou` |
| `409` | `O agendamento não está confirmado` |
| `403` | `Este agendamento não é seu` (profissional em agendamento de outro) |

Se a validação falhar, o agendamento **não** é concluído.

## 2. Confirmar ou corrigir pagamento

`PUT /api/appointments/{id}/payment`

```json
{ "paidCents": 4000, "paymentMethod": "CASH" }
```

- Atendimento `COMPLETED` com `PENDING`: **confirma** o pagamento. Dono, gerente ou o profissional do agendamento.
- Atendimento já `PAID`: **corrige**. Só dono ou gerente. A versão anterior continua no histórico;
  a comissão é recalculada sobre o novo valor **com o percentual da época do primeiro pagamento**.

Resposta `200`: `AppointmentView` atualizado.

| Erro | Mensagem |
|---|---|
| `400` | as mesmas de valor e forma de pagamento do item 1 |
| `403` | `Só o dono ou o gerente pode corrigir um pagamento já confirmado` · `Este agendamento não é seu` |
| `409` | `Só atendimentos concluídos recebem pagamento` |

Para transformar um concluído pendente em falta: `POST /api/appointments/{id}/no-show`.
Se já houver pagamento: `409 Este atendimento já tem pagamento confirmado`.

## 3. Histórico (auditoria) do pagamento

`GET /api/appointments/{id}/payments` — dono, gerente, ou o profissional do agendamento.

Resposta `200`: lista da versão mais recente para a mais antiga (vazia se nunca houve pagamento).

```json
[
  { "id": "…", "paidCents": 4000, "paymentMethod": "CASH", "commissionPercent": 40.00,
    "professionalCents": 1600, "houseCents": 2400,
    "recordedBy": "…", "recordedByName": "Dona A", "recordedAt": "2027-01-10T18:02:11Z",
    "supersededAt": null, "current": true },
  { "id": "…", "paidCents": 5000, "paymentMethod": "PIX", "commissionPercent": 40.00,
    "professionalCents": 2000, "houseCents": 3000,
    "recordedBy": "…", "recordedByName": "Carlos", "recordedAt": "2027-01-10T15:31:40Z",
    "supersededAt": "2027-01-10T18:02:11Z", "current": false }
]
```

`professionalCents + houseCents = paidCents`, sempre. `current: true` é o que vale no financeiro.

## 4. Comissão do profissional

`PUT /api/professionals/{id}/commission` — **só o dono**.

```json
{ "commissionPercent": 40 }
```

Resposta `200`: `ProfessionalView` (com `commissionPercent`). O valor também vem em
`GET /api/professionals` e `GET /api/professionals/{id}`.

Vale para os próximos pagamentos confirmados. Pagamentos já confirmados não mudam.
O dono que também atende tem o próprio `ProfessionalView` e segue a mesma regra.

| Erro | Mensagem |
|---|---|
| `400` | `Informe o percentual de comissão` · `A comissão deve ficar entre 0 e 100%` · `A comissão aceita no máximo 2 casas decimais` |
| `403` | `Sem permissão para esta ação` |
| `404` | `Profissional não encontrado` |

Cálculo: parte do profissional = `paidCents × percentual ÷ 100`, arredondada para o centavo mais
próximo (meio centavo sobe); a casa fica com o resto.

## 5. Relatório financeiro

`GET /api/finance/report?from=AAAA-MM-DD&to=AAAA-MM-DD[&professionalId=…]`

- Dono e gerente: todos os profissionais, ou um só com `professionalId`.
- Profissional: sempre só os próprios números. `professionalId` de outro → `403`.
- Conta **só pagamento confirmado**, pela data do atendimento. Futuro, cancelado, falta e pendente não entram.
- Período máximo: 366 dias.

Resposta `200`:

```json
{
  "from": "2027-01-01", "to": "2027-01-31", "professionalId": null,
  "totalReceivedCents": 13000, "totalProfessionalCents": 6000, "totalHouseCents": 7000,
  "paidCount": 2, "averageTicketCents": 6500,
  "byProfessional": [
    { "professionalId": "…", "professionalName": "Ana", "receivedCents": 5000,
      "professionalCents": 2000, "houseCents": 3000, "paidCount": 1, "averageTicketCents": 5000 }
  ],
  "byMethod": [ { "paymentMethod": "PIX", "receivedCents": 13000, "paidCount": 2 } ]
}
```

`professionalId` na resposta é o filtro aplicado (para o profissional logado, o id dele).
Sem pagamentos no período: totais `0` e listas vazias. Ticket médio é arredondado para o centavo mais próximo.

| Erro | Mensagem |
|---|---|
| `400` | `Datas inválidas. Use o formato AAAA-MM-DD` · `Período inválido (máximo de 366 dias)` · `Requisição inválida` (sem `from`/`to`) |
| `403` | `Você só pode ver o seu próprio financeiro` |

## 6. Ficha do cliente

`GET /api/customers/{id}/summary`

```json
{
  "customerId": "…",
  "completedVisits": 3, "paidVisits": 2, "pendingConfirmationVisits": 1,
  "noShows": 1, "lastVisitAt": "2027-01-12T15:00:00Z",
  "totalSpentCents": 8501, "averageTicketCents": 4251,
  "topServices": [ { "serviceId": "…", "serviceName": "Corte", "count": 2 } ]
}
```

- `completedVisits`: atendimentos `COMPLETED`. `paidVisits`: os com pagamento confirmado.
- `noShows`: agendamentos com status `NO_SHOW`. (O `absenceCount` do cliente, que já existia, também soma
  cancelamento e remarcação fora do prazo.)
- `lastVisitAt`: início do atendimento concluído mais recente, ou `null`.
- `totalSpentCents` e `averageTicketCents`: só pagamento confirmado.
- `topServices`: até 5, do mais feito para o menos (atendimentos concluídos).

## 7. Histórico de atendimentos do cliente

`GET /api/customers/{id}/appointments?page=0&size=20` (`size` máximo 100)

Resposta `200`: lista de `AppointmentView`, do mais recente para o mais antigo, com data, serviço,
profissional, status e `paidCents` quando houver. Inclui agendamentos futuros confirmados; não inclui reservas não confirmadas.

Permissão dos itens 6 e 7: dono e gerente veem tudo. O profissional só abre cliente que já atendeu
(senão `403 Este cliente não é seu`) e, nesse caso, **números e lista consideram só os atendimentos dele**.
`404 Cliente não encontrado` para id inexistente ou de outro estabelecimento.

## `GET /api/finance/pending-payments`

Atendimentos `COMPLETED` sem pagamento confirmado (`paymentStatus = PENDING`), de qualquer data, do mais antigo para o
mais recente. Dono e gerente veem o estabelecimento inteiro; o profissional, só os próprios.

| Parâmetro | Padrão | Observação |
|---|---|---|
| `page` | `0` | começa em zero |
| `size` | `20` | ajustado para o intervalo 1–100 (a resposta informa o valor usado) |
| `professionalId` | todos | filtro para dono/gerente; o profissional só pode informar o próprio |

```json
{
  "items": [
    {
      "appointmentId": "…", "startAt": "2026-11-02T15:00:00Z",
      "customerId": "…", "customerName": "João", "customerPhone": "+5511999990000",
      "serviceId": "…", "serviceName": "Corte",
      "professionalId": "…", "professionalName": "Ana",
      "priceCents": 5000, "daysPending": 58
    }
  ],
  "page": 0, "size": 20, "totalCount": 1, "totalPriceCents": 5000
}
```

- `daysPending`: períodos completos de 24h desde `startAt` (atendimento de hoje = `0`).
- `totalCount` e `totalPriceCents` consideram todos os pendentes do filtro, não só a página. `totalPriceCents` é a soma
  dos preços dos serviços, **não é receita**: nada disso entra em `/api/finance/report`.
- Para resolver um item: `PUT /api/appointments/{id}/payment` (veio e pagou) ou `POST /api/appointments/{id}/no-show`
  (faltou).

| Status | `error` |
|---|---|
| `400` | `Requisição inválida…` (parâmetro malformado) |
| `401` | sem sessão |
| `403` | `Você só pode ver o seu próprio financeiro` |
