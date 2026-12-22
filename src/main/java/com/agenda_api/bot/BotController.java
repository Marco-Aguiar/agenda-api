package com.agenda_api.bot;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Webhook do WhatsApp Cloud API (Meta). Rota aberta: a segurança é o token de verificação e a assinatura. */
@RestController
@RequestMapping("/api/bot")
public class BotController {

    private final BotWebhookService webhook;

    public BotController(BotWebhookService webhook) {
        this.webhook = webhook;
    }

    @GetMapping("/whatsapp")
    public ResponseEntity<String> verify(@RequestParam(name = "hub.mode", required = false) String mode,
                                         @RequestParam(name = "hub.verify_token", required = false) String token,
                                         @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if (webhook.verify(mode, token)) return ResponseEntity.ok(challenge == null ? "" : challenge);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body("forbidden");
    }

    @PostMapping("/whatsapp")
    public ResponseEntity<Void> receive(@RequestBody String body,
                                        @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
        webhook.process(body, signature);
        return ResponseEntity.ok().build();
    }
}
