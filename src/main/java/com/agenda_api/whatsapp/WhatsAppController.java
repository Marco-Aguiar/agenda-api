package com.agenda_api.whatsapp;

import com.agenda_api.whatsapp.WhatsAppConnectionService.ConnectRequest;
import com.agenda_api.whatsapp.WhatsAppConnectionService.ConnectionView;
import com.agenda_api.whatsapp.WhatsAppTemplateService.TemplateView;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** WhatsApp Business do estabelecimento do token, conectado pelo Embedded Signup da Meta. */
@RestController
@RequestMapping("/api/integrations/whatsapp")
public class WhatsAppController {

    private final WhatsAppConnectionService connections;
    private final WhatsAppTemplateService templates;

    public WhatsAppController(WhatsAppConnectionService connections, WhatsAppTemplateService templates) {
        this.connections = connections;
        this.templates = templates;
    }

    /** Situação da conexão e os dados para o frontend abrir o Embedded Signup. Nunca devolve token. */
    @GetMapping
    public ConnectionView status() {
        return connections.status();
    }

    @PostMapping("/connect")
    public ConnectionView connect(@Valid @RequestBody ConnectRequest request) {
        ConnectionView view = connections.connect(request);
        templates.provisionAfterConnect();
        return view;
    }

    @PostMapping("/reconnect")
    public ConnectionView reconnect(@Valid @RequestBody(required = false) ConnectRequest request) {
        ConnectionView view = connections.reconnect(request);
        templates.provisionAfterConnect();
        return view;
    }

    @DeleteMapping
    public ConnectionView disconnect() {
        return connections.disconnect();
    }

    @GetMapping("/templates")
    public List<TemplateView> templates() {
        return templates.list();
    }

    /** Cria os templates que faltam na WABA e atualiza o status dos demais. Pode ser repetido à vontade. */
    @PostMapping("/templates/sync")
    public List<TemplateView> syncTemplates() {
        return templates.sync();
    }
}
