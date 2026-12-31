# Contrato da API: LGPD (termos, consentimento, exportação e exclusão)

Para o agenda-web. Vale a partir da migration `V14`. Convenções de sempre:

- Sessão por cookie ou `Authorization: Bearer <token>` (ver [contrato-sessao-cookie.md](contrato-sessao-cookie.md)).
- Instantes em ISO-8601 UTC. Dinheiro em centavos inteiros.
- Todo erro volta como `{"error":"mensagem pronta para mostrar"}`.
- `401` sem sessão; `403` papel sem permissão; `404` recurso inexistente **ou de outro estabelecimento**.

Papéis no tratamento: o **estabelecimento é o controlador** dos dados dos clientes dele; a **plataforma é a operadora**.
Por isso quem exporta e exclui dados de cliente é o estabelecimento, pelo painel.

## Ordem de publicação (leia antes de subir)

A variável `LEGAL_ENFORCE` (padrão `true`) liga as duas exigências novas:

1. o dono só usa o painel depois de aceitar a versão vigente dos termos (`428`);
2. o link público só agenda com `transactionalConsent: true`.

Com o agenda-web atual (sem as telas novas), `true` **bloqueia todos os donos e o agendamento pelo link**.
Publique a API com `LEGAL_ENFORCE=false`, publique o web com as telas deste contrato e só então mude para `true`.
Com `false`, tudo o mais já funciona: os endpoints existem, aceite e consentimento enviados são gravados, e a
regra de elegibilidade da reativação já vale.

## O que mudou em contratos existentes

Nenhuma rota ou campo foi removido ou renomeado.

| Onde | Mudança |
|---|---|
| `POST /api/auth/signup` | campos novos opcionais `acceptedTermsVersion` e `acceptedPrivacyVersion` |
| Toda rota do painel, para o **dono** | pode responder `428` enquanto ele não aceitar a versão vigente |
| `POST /api/public/{slug}/appointments` | campos novos `transactionalConsent` e `marketingConsent` |
| `POST /api/public/{slug}/appointments/{id}/confirm` | os mesmos dois campos novos |
| `GET /api/customers/inactive` | campos novos `marketingConsent` e `eligible` em cada item; parâmetro novo `eligibleOnly` |
| `POST /api/customers/{id}/reactivation/contact` | `409` novo: cliente sem consentimento de marketing |
| `PUT /api/customers/{id}/reactivation/opt-out` | `optOut: true` agora também revoga o consentimento de marketing |
| `GET /api/customers` (busca) | cliente excluído não aparece mais |
| `CustomerResponse`, `AppointmentView` | `phone`/`customerPhone` pode vir `null` e o nome vem `"Cliente removido"` quando o cliente foi excluído |
| Área do cliente (`/api/public/{slug}/me...`) | `401` para cliente excluído, mesmo com token ainda dentro da validade |

---

# Parte 1 — Termos de uso e política de privacidade

## `GET /api/legal` (público, sem sessão)

```json
{
  "terms":   { "version": "rascunho-1", "effectiveDate": "2026-12-30", "url": null, "text": "# Termos de Uso\n..." },
  "privacy": { "version": "rascunho-1", "effectiveDate": "2026-12-30", "url": null, "text": "# Política de Privacidade\n..." },
  "transactionalConsent": { "version": "rascunho-1", "text": "Concordo em receber mensagens sobre o meu agendamento..." },
  "marketingConsent":     { "version": "rascunho-1", "text": "Aceito que este estabelecimento entre em contato..." }
}
```

- `terms` e `privacy`: vem **`text` (Markdown) ou `url`**, nunca os dois. Com `LEGAL_TERMS_URL` / `LEGAL_PRIVACY_URL`
  configuradas, `url` vem preenchida e `text` vem `null`: mostre o link.
- `transactionalConsent.text` e `marketingConsent.text` são os rótulos das caixas de seleção do link público.
  Mostre o texto como veio: a versão gravada no consentimento é a deste texto.
- Use esta rota também para a página pública de termos/privacidade do rodapé do link do estabelecimento.

## Aceite no cadastro: `POST /api/auth/signup`

Mostre os dois documentos, exija a caixa "li e aceito" e envie as versões que foram exibidas:

```json
{ "businessName": "...", "ownerName": "...", "email": "...", "password": "...",
  "acceptedTermsVersion": "rascunho-1", "acceptedPrivacyVersion": "rascunho-1" }
```

| Situação | Resposta |
|---|---|
| versões iguais às vigentes | `201`, aceite gravado (versão, quando e qual usuário) |
| só uma das duas enviada | `400` `Informe termsVersion e privacyVersion aceitas` |
| versão diferente da vigente (mudou enquanto a tela estava aberta) | `409` `Os termos foram atualizados. Leia e aceite a versão atual`. Nada é criado: recarregue `GET /api/legal` |
| nenhuma das duas enviada | `201`, **sem aceite**: o dono cai no bloqueio abaixo até aceitar |

## Bloqueio do dono sem aceite da versão vigente: `428`

Quando a versão de `terms` ou `privacy` muda (configuração do servidor), o aceite antigo deixa de valer.
Enquanto o **dono** não aceitar a versão vigente, toda rota do painel responde:

```
HTTP 428
{"error":"Aceite os termos de uso e a política de privacidade para continuar"}
```

Comportamento exato:

- Bloqueia só o papel **OWNER**. Gerente e profissional continuam trabalhando.
- Continuam liberadas para o dono: `/api/auth/*` (inclusive `GET /api/auth/me` e logout) e `/api/legal/*`.
- **O cliente final não é afetado**: `/api/public/*` e `GET /api/legal` seguem abertos, o link público agenda normalmente.
- No web: trate `428` em um interceptor global, abrindo a tela de aceite. Depois do aceite, repita a chamada.

## `GET /api/legal/acceptance` (dono)

```json
{ "required": true, "enforced": true, "termsVersion": "rascunho-1", "privacyVersion": "rascunho-1", "acceptedAt": null }
```

- `required`: falta aceitar a versão vigente. `acceptedAt`: quando ele aceitou a versão vigente (`null` se não aceitou).
- `enforced`: valor de `LEGAL_ENFORCE`. Com `false` a API não bloqueia, mas `required` continua dizendo a verdade:
  mostre a tela de aceite mesmo assim.
- `403` para gerente e profissional.

## `POST /api/legal/acceptance` (dono)

Corpo: `{ "termsVersion": "rascunho-1", "privacyVersion": "rascunho-1" }`. Resposta: o mesmo objeto do `GET`, com
`required: false`. Idempotente.

| Erro | Quando |
|---|---|
| `400` `Informe termsVersion e privacyVersion aceitas` | faltou campo |
| `409` `Os termos foram atualizados. Leia e aceite a versão atual` | versão enviada não é a vigente |

---

# Parte 2 — Consentimento do cliente final

Dois consentimentos separados, cada um com versão do texto, data, origem e revogação:

| Tipo | Para quê | Obrigatório? |
|---|---|---|
| `TRANSACTIONAL` | agendar e receber código, confirmação, lembrete, cancelamento e remarcação | sim, para agendar pelo link |
| `MARKETING` | o estabelecimento entrar em contato para reativação | não |

Regras:

- **Mensagem transacional nunca depende do consentimento de marketing.** Confirmação e lembrete saem do mesmo jeito.
- Origem (`source`): `LINK` (o próprio cliente, no link público), `PANEL` (a equipe registrou), `WHATSAPP` (reservado).
- Revogar não apaga: a linha ganha `revokedAt` e `revokedSource`. Vigente = `revokedAt` nulo.
- Se o texto mudar de versão, quem já consentiu continua com o consentimento da versão antiga (pendência jurídica abaixo).

## No link público

Na tela de dados do cliente mostre duas caixas, com os textos de `GET /api/legal`:

- `transactionalConsent`: obrigatória, impede o envio se desmarcada.
- `marketingConsent`: opcional, **desmarcada por padrão**.

Envie os dois campos **na reserva e na confirmação**:

```
POST /api/public/{slug}/appointments
{ "itemId": "...", "professionalId": "...", "at": "2027-01-12T10:00", "name": "...", "email": "...", "phone": "...",
  "transactionalConsent": true, "marketingConsent": false }

POST /api/public/{slug}/appointments/{id}/confirm
{ "code": "123456", "transactionalConsent": true, "marketingConsent": false }
```

Por que nos dois: o consentimento só é **gravado quando o agendamento é confirmado**, isto é, depois de o cliente
provar que o celular é dele. Na reserva de cliente não identificado nada é gravado (qualquer pessoa pode digitar o
celular de outra); o campo ali só serve para recusar cedo, antes de enviar o código.

| Chamada | `transactionalConsent` | Gravação |
|---|---|---|
| reserva, cliente **não** identificado | obrigatório `true` | nenhuma |
| `/confirm` | obrigatório `true` | grava os dois (os marcados) |
| reserva, cliente **identificado** (resposta `confirmed: true`) | obrigatório `true` só se ele ainda não tem o transacional vigente | grava os dois (os marcados) |

- Sem o aceite obrigatório: `400` `Para agendar, aceite receber as mensagens sobre o seu agendamento`.
  No `/confirm`, esse `400` não gasta tentativa de código e a reserva continua valendo: corrija e reenvie.
- `marketingConsent: true` grava; `false` ou ausente **não revoga** um consentimento que já existe.
  Para revogar use a rota da área do cliente abaixo.
- Com `LEGAL_ENFORCE=false`, `transactionalConsent` deixa de ser exigido; o que vier `true` é gravado.

## Área do cliente

`GET /api/public/{slug}/me/consents` (sessão do cliente):

```json
{ "customerId": "...", "transactional": true, "marketing": false,
  "history": [
    { "id": "...", "type": "MARKETING", "textVersion": "rascunho-1", "source": "LINK",
      "grantedAt": "2027-01-10T13:00:00Z", "revokedAt": "2027-01-11T09:00:00Z", "revokedSource": "LINK" },
    { "id": "...", "type": "TRANSACTIONAL", "textVersion": "rascunho-1", "source": "LINK",
      "grantedAt": "2027-01-10T13:00:00Z", "revokedAt": null, "revokedSource": null }
  ] }
```

`PUT /api/public/{slug}/me/consents/marketing` com `{ "granted": true | false }`: o cliente autoriza ou cancela o
contato de reativação. Devolve o mesmo objeto. Idempotente. `400` `Informe granted (true ou false)`.

O transacional não tem revogação avulsa: sem ele não há agendamento. Quem não quer mais nenhum contato pede a
exclusão ao estabelecimento (Parte 4).

## No painel (ficha do cliente)

`GET /api/customers/{id}/consents` (dono, gerente; profissional só de cliente que já atendeu): mesmo objeto acima.

`PUT /api/customers/{id}/consents/marketing` com `{ "granted": true | false }`, para quando o cliente pede no balcão:

| Quem | `granted: false` (revogar) | `granted: true` (registrar) |
|---|---|---|
| dono, gerente | sim | sim |
| profissional (cliente que já atendeu) | sim | `403` `Só o dono ou o gerente pode registrar consentimento de marketing` |

Registrar consentimento desfaz um opt-out de reativação em vigor. `404` para cliente excluído.

## Reativação (clientes sumidos)

**Regra: cliente sem consentimento de marketing vigente aparece na lista marcado como inelegível e não pode ser
marcado como contatado.** Ele continua na lista para a equipe saber que falta pedir o consentimento.

`GET /api/customers/inactive`, em cada item:

| Campo novo | Significado |
|---|---|
| `marketingConsent` | tem consentimento de marketing vigente |
| `eligible` | pode ser chamado para reativação (hoje igual a `marketingConsent`) |

Parâmetro novo `eligibleOnly=true`: devolve só os elegíveis. Padrão `false`.

Continuam **fora** da lista: quem pediu para não ser chamado (opt-out), bloqueado, com agendamento futuro
confirmado, contatado dentro do prazo e, agora, cliente excluído.

`POST /api/customers/{id}/reactivation/contact`: `409` `Este cliente não autorizou contato de reativação` se
`eligible` for `false`. No web, desabilite o botão "marcar contatado" e mostre o motivo.

`PUT /api/customers/{id}/reactivation/opt-out`:

- `optOut: true`: além do que já fazia, **revoga o consentimento de marketing** (origem `PANEL`).
- `optOut: false` (dono/gerente): tira o opt-out, mas **não devolve o consentimento**. O cliente volta a aparecer
  na lista como inelegível até consentir de novo (link, área do cliente ou `PUT .../consents/marketing`).

**Atenção na migração:** ninguém tem consentimento de marketing antes da `V14`. No primeiro dia, todos os clientes
existentes aparecem como inelegíveis. Não há como presumir consentimento.

---

# Parte 3 — Exportação dos dados de um cliente

## `GET /api/customers/{id}/export` (dono, gerente)

```json
{
  "exportedAt": "2027-01-12T15:00:00Z",
  "customer": { "id": "...", "name": "Elisa Prado", "phone": "+5511999990000", "email": "elisa@exemplo.com",
                "phoneVerifiedAt": "2027-01-02T12:00:00Z", "customerSince": "2026-11-20T10:00:00Z", "anonymizedAt": null },
  "consents": [ { "id": "...", "type": "MARKETING", "textVersion": "rascunho-1", "source": "LINK",
                  "grantedAt": "...", "revokedAt": null, "revokedSource": null } ],
  "appointments": [ { "id": "...", "startAt": "...", "endAt": "...", "status": "COMPLETED", "source": "LINK",
                      "serviceName": "Corte", "professionalName": "Ana", "priceCents": 5000, "countsAsAbsence": false } ],
  "payments": [ { "appointmentId": "...", "serviceAt": "...", "paidCents": 4000, "method": "PIX", "recordedAt": "..." } ],
  "absences": { "count": 1, "appointments": [ { "id": "...", "status": "NO_SHOW", "countsAsAbsence": true, "...": "..." } ] },
  "reactivation": { "optOut": false, "optOutAt": null, "contacts": [ { "contactedAt": "...", "note": "Liguei na terça" } ] }
}
```

- `appointments`: todos, do mais recente para o mais antigo (reservas não confirmadas não entram).
- `payments`: só pagamentos confirmados vigentes (correções substituídas não entram).
- `absences.count`: contador de faltas do cadastro; `absences.appointments`: os agendamentos que contaram como falta.
- Nunca leva código de verificação, hash, token, senha nem dado de outro estabelecimento.
- No web: ofereça como download de arquivo `.json` (`Content-Type` é `application/json`).
- Cada chamada grava auditoria (`CUSTOMER_EXPORTED`: quem, quando, cliente, estabelecimento). Não chame para pré-visualizar.
- `403` para profissional, mesmo de cliente que ele atende. `404` para cliente de outro estabelecimento.

---

# Parte 4 — Exclusão do cliente (anonimização)

## `POST /api/customers/{id}/anonymize` (**só o dono**)

Corpo opcional: `{ "reason": "Pedido do titular no balcão" }` (até 500 caracteres; não escreva dados pessoais aqui).

Resposta `200`:

```json
{ "customerId": "...", "anonymizedAt": "2027-01-12T15:00:00Z", "cancelledAppointments": 1 }
```

**É irreversível.** Peça confirmação explícita na tela. O que acontece, em uma única transação:

| Dado | Destino |
|---|---|
| Nome | vira `"Cliente removido"` |
| Telefone, e-mail, verificação do telefone | apagados |
| Observações dos contatos de reativação | apagadas (data e autor do contato ficam) |
| Texto e parâmetros das notificações do cliente e dos avisos à equipe sobre os agendamentos dele | substituídos por `"Conteúdo removido: cliente excluído"` |
| Mensagens ainda na fila para o cliente | canceladas, não são enviadas |
| Códigos de verificação e conversa do bot daquele celular | apagados |
| Consentimentos vigentes | revogados (o histórico fica como prova) |
| **Agendamentos futuros** (confirmados que ainda não terminaram) | **cancelados sem avisar o cliente**; o evento do Google Agenda é removido |
| Reservas não confirmadas | apagadas |
| Agendamentos passados, **pagamentos e comissão** | **preservados**, agora ligados a "Cliente removido" |
| Contador de faltas, histórico de bloqueio | preservados (não identificam ninguém) |

Depois da exclusão:

- não recebe mensagem (não há telefone) e não aparece em sumidos nem na busca de clientes;
- `GET /api/customers/{id}`, `/summary`, `/appointments` e `/export` continuam respondendo, sem dado pessoal;
- a área do cliente com o token antigo responde `401`; tentar agendar com ele responde `409`
  `Este cadastro foi excluído. Faça um novo agendamento informando seus dados`;
- o celular antigo não abre sessão; se a pessoa agendar de novo, nasce um **cadastro novo**, sem ligação com o antigo;
- a equipe não consegue criar agendamento para o cadastro excluído (`409`).

A equipe **não é notificada** do cancelamento dos agendamentos futuros: `cancelledAppointments` diz quantos foram,
mostre isso na confirmação.

| Erro | Quando |
|---|---|
| `403` `Sem permissão para esta ação` | gerente ou profissional |
| `404` `Cliente não encontrado` | não existe ou é de outro estabelecimento |
| `409` `Este cliente já foi excluído` | segunda chamada |
| `400` `O motivo aceita no máximo 500 caracteres` | `reason` longo demais |

Por que só o dono: é irreversível e cancela agenda. Gerente exporta, mas não exclui.

---

# Parte 5 — Auditoria

## `GET /api/audit` (**só o dono**)

Parâmetros: `customerId` (opcional), `page` (padrão 0), `size` (padrão 50, máximo 100). Do mais recente para o mais antigo.

```json
[ { "id": "...", "action": "CUSTOMER_ANONYMIZED", "actorId": "...", "actorRole": "OWNER", "customerId": "...",
    "detail": "agendamentos cancelados=1 motivo=Pedido do titular no balcão", "createdAt": "2027-01-12T15:00:00Z" } ]
```

| `action` | Quando | `detail` |
|---|---|---|
| `TERMS_ACCEPTED` | dono aceitou termos e política (cadastro ou tela de aceite) | `termos=<versão> privacidade=<versão>` |
| `CONSENT_GRANTED` | consentimento registrado | `<tipo> versao=<versão> origem=<origem>` |
| `CONSENT_REVOKED` | consentimento revogado (inclui opt-out e exclusão) | idem |
| `CUSTOMER_EXPORTED` | exportação de dados | vazio |
| `CUSTOMER_ANONYMIZED` | exclusão | `agendamentos cancelados=<n> motivo=<texto>` |

- `actorRole` `CUSTOMER`: foi o próprio cliente, e `actorId` é o id dele. Nos demais, `actorId` é o usuário da equipe.
- `detail` nunca leva nome, telefone ou e-mail. A trilha não pode ser alterada nem apagada pela aplicação (trigger no banco).

---

# Retenção sugerida

Nada disto é apagado automaticamente hoje (ver pendências). Prazos sugeridos, a validar com o jurídico:

| Dado | Onde | Retenção sugerida | Observação |
|---|---|---|---|
| Logs da aplicação | stdout / agregador | 30 dias | já saem sem nome, e-mail ou telefone (só ids, com máscara em erros) |
| Notificações enviadas | `notifications` | 90 dias | guardam o texto da mensagem; a de código guarda o código em claro nos parâmetros do template: apagar essas em 24 h |
| Códigos de verificação | `verification_codes` | 24 h depois de vencidos | só hash, mas ligados ao telefone |
| Sessões revogadas | Redis | já expiram sozinhas | TTL igual à validade do token (12 h equipe, 2 h cliente) |
| Tokens de redefinição de senha | `password_reset_tokens` | 7 dias depois de usados/vencidos | só hash |
| Conversa do bot | `bot_sessions` | 30 dias sem atividade | |
| Consentimentos e aceites de termos | `customer_consents`, `terms_acceptances` | enquanto durar a relação + 5 anos | prova de consentimento |
| Auditoria | `audit_events` | 5 anos | para apagar é preciso desligar o trigger `audit_events_protect` como dono do banco |
| Agendamentos, pagamentos e comissão | `appointments`, `appointment_payments` | 5 anos (prazo fiscal a confirmar) | sem dado pessoal depois da exclusão do cliente |
| Backups | remoto (rclone) | `BACKUP_RETENTION_DAYS` (padrão 14) | um cliente excluído continua nos backups até eles expirarem |

---

# Textos que precisam de revisão jurídica

Todos estão em `src/main/resources/legal/` e saem marcados como rascunho:

| Arquivo | O que é |
|---|---|
| `termos-de-uso.md` | Termos de uso da plataforma (estrutura com seções `[A REVISAR]`) |
| `politica-de-privacidade.md` | Política de privacidade (estrutura com seções `[A REVISAR]`) |
| `consentimento-transacional.txt` | Rótulo da caixa obrigatória do link público |
| `consentimento-marketing.txt` | Rótulo da caixa opcional do link público |

Com o texto final aprovado: substitua o arquivo (ou configure `LEGAL_TERMS_URL` / `LEGAL_PRIVACY_URL`) e troque a
versão (`LEGAL_TERMS_VERSION`, `LEGAL_PRIVACY_VERSION`, `LEGAL_CONSENT_*_VERSION`) e a data (`LEGAL_*_DATE`).
Trocar a versão de termos ou política obriga todos os donos a aceitar de novo.

Também são textos novos mostrados ao usuário (mensagens de erro), a revisar no tom, não no mérito jurídico:
`Aceite os termos de uso e a política de privacidade para continuar`,
`Para agendar, aceite receber as mensagens sobre o seu agendamento`,
`Este cliente não autorizou contato de reativação`,
`Este cadastro foi excluído. Faça um novo agendamento informando seus dados`.

# Pendências e decisões a validar

1. **Base legal do transacional.** Foi implementado como consentimento, como pedido. O jurídico pode preferir
   "execução de contrato", o que dispensaria a caixa obrigatória.
2. **Mudança de versão do texto de consentimento** não invalida consentimentos já dados. Decidir se o de marketing
   precisa ser renovado.
3. **Bot do WhatsApp e agendamento pelo painel não registram consentimento.** O cliente que só agenda por esses
   canais fica sem transacional registrado e inelegível para reativação até consentir.
4. **Clientes anteriores à `V14`** não têm consentimento nenhum: todos inelegíveis para reativação no primeiro dia.
5. **Retenção é só documentação**: não há rotina que apague notificações, códigos ou conversas antigas.
6. **Google Agenda:** eventos de agendamentos **passados** continuam com nome e telefone na agenda do profissional.
   Só os futuros cancelados são removidos.
7. **Backups** guardam os dados do cliente excluído até expirarem.
8. **Direitos do titular são exercidos pelo estabelecimento.** Não há rota para o cliente exportar ou excluir os
   próprios dados sozinho pelo link público.
9. **Equipe (dono, gerente, profissional)** também é titular de dados: não há exportação/exclusão de usuário da equipe.
10. **Motivo da exclusão** é texto livre do dono e fica na auditoria: orientar na tela a não escrever dados pessoais.
11. **DPO/encarregado, contrato de operador (DPA) com os estabelecimentos e registro de operações** ficam fora do código.
