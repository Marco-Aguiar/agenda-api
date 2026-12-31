-- V16: importação manual da conexão WhatsApp (piloto assistido), ao lado do Embedded Signup.
-- source: por onde a credencial vigente entrou. imported_by/imported_at: quem importou à mão e quando
-- (nulos no Embedded Signup). webhook_*: situação da assinatura do webhook da WABA; na importação manual
-- a falha da assinatura não impede a conexão, só fica registrada (mensagem já sem segredo).
ALTER TABLE whatsapp_connections
    ADD COLUMN source                text NOT NULL DEFAULT 'EMBEDDED_SIGNUP' CHECK (source IN ('EMBEDDED_SIGNUP', 'MANUAL')),
    ADD COLUMN imported_by           uuid REFERENCES users(id),
    ADD COLUMN imported_at           timestamptz,
    ADD COLUMN webhook_subscribed_at timestamptz,
    ADD COLUMN webhook_error         text CHECK (char_length(webhook_error) <= 300),
    ADD CONSTRAINT whatsapp_connections_import_check CHECK ((source = 'MANUAL') = (imported_at IS NOT NULL));

-- Até aqui só se conectava com a assinatura do webhook feita: conexões reais vigentes já estão assinadas.
UPDATE whatsapp_connections SET webhook_subscribed_at = connected_at WHERE status = 'CONNECTED' AND NOT simulated;
