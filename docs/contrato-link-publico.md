# Contrato: publicação do link público e calendário

## Prontidão do estabelecimento

`GET /api/tenant/readiness` (dono, gerente ou profissional; sempre o estabelecimento do token)

```json
{ "ready": false, "missing": ["PROFESSIONAL_SETUP", "WHATSAPP"] }
```

| Código em `missing` | O que falta |
|---|---|
| `SERVICES` | Pelo menos 1 serviço ou combo ativo |
| `PROFESSIONALS` | Pelo menos 1 profissional ativo |
| `PROFESSIONAL_SETUP` | Um mesmo profissional ativo com oferta ativa de item ativo (duração > 0, preço >= 0), pelo menos 1 janela de trabalho **e** fonte da agenda definida (Google conectado ou agenda interna declarada) |
| `BUSINESS_HOURS` | Horário de funcionamento do estabelecimento |
| `WHATSAPP` | Conexão ativa do WhatsApp Business do estabelecimento (`active: true` em `GET /api/integrations/whatsapp`). Preencher `whatsappPhoneId` não conta mais |

Todos os itens que faltam vêm juntos. Fonte da agenda e conexão do WhatsApp estão em
[contrato-fonte-agenda-whatsapp.md](contrato-fonte-agenda-whatsapp.md).

## Trava do link público

`GET /api/public/{slug}` responde sempre, agora com `bookingEnabled` (boolean). Com `false`, mostre
"agendamento ainda não liberado". O campo é calculado a cada chamada (o resto da vitrine segue em cache).

Com o link não liberado, respondem `409 {"error":"O agendamento online deste estabelecimento ainda não está liberado"}`,
sem criar reserva ou código e sem enviar WhatsApp:

- `GET .../availability` e `GET .../availability/calendar`
- `POST .../appointments`
- `POST .../appointments/{id}/confirm` e `.../resend-code`
- `POST .../me/code`

Continuam funcionando: `/me`, `/me/token`, `/me/logout`, consentimentos, `/me/appointments`, cancelar e remarcar.
A remarcação fica aberta porque altera um agendamento que já existe. Quem não tem sessão não consegue
pedir um código novo enquanto o link estiver travado.

## Calendário

`GET /api/public/{slug}/availability/calendar?itemId=&professionalId=&from=&days=`

| Parâmetro | Regra |
|---|---|
| `itemId` | obrigatório; `404` se não existe, `409` se inativo |
| `professionalId` | opcional; vazio = qualquer. `400` se não faz o serviço |
| `from` | `AAAA-MM-DD`; padrão hoje no fuso do estabelecimento; até 1 ano antes ou depois de hoje |
| `days` | 1 a 31; padrão 14 |

```json
{
  "timezone": "America/Sao_Paulo",
  "from": "2027-01-12",
  "days": [
    { "date": "2027-01-12",
      "slots": [ { "time": "09:00", "startAt": "2027-01-12T12:00:00Z", "status": "FREE" } ] }
  ]
}
```

| `status` | Cor sugerida | Significado |
|---|---|---|
| `FREE` | verde | livre e reservável |
| `BOOKED` | vermelho | o atendimento não cabe por causa de um agendamento confirmado |
| `PENDING` | amarelo | o atendimento não cabe por causa de reserva ainda dentro do prazo |
| `UNAVAILABLE` | cinza | fora do expediente, folga, feriado, passado, menos de 1 h ou mais de 30 dias de antecedência, fora da grade |

Nenhum dado de quem ocupa o horário é devolvido.

### Decisões

- **Grade:** as linhas são a união dos inícios possíveis (janelas semanais e expedientes especiais do
  período, com a duração do item e o `slotStep` de cada profissional considerado) e se repetem em todos
  os dias. Grades diferentes geram linhas intercaladas; num horário fora da grade de um profissional,
  ele conta como `UNAVAILABLE`. Sem nenhum expediente cadastrado, `slots` vem vazio.
- **Precedência com "qualquer profissional":** `FREE` > `PENDING` > `BOOKED` > `UNAVAILABLE`. `PENDING`
  vence `BOOKED` porque o horário ainda pode abrir quando a reserva vencer.
- **Um mesmo profissional** com confirmado e reserva no mesmo intervalo: `BOOKED`.
- **Tempo antes de ocupação:** passado ou sem antecedência é `UNAVAILABLE`, mesmo que esteja ocupado.
- A resposta não diz quem atenderia: sem preferência, o rodízio decide na reserva.
