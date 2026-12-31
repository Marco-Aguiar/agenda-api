package com.agenda_api.whatsapp;

import com.agenda_api.whatsapp.WhatsAppConnectionService.ConnectRequest;
import com.agenda_api.whatsapp.WhatsAppConnectionService.ConnectionView;
import com.agenda_api.whatsapp.WhatsAppConnectionService.ManualRequest;
import com.agenda_api.whatsapp.WhatsAppTemplateService.TemplateView;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** WhatsApp Business do estabelecimento do token, conectado pelo Embedded Signup da Meta ou importado à mão. */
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

    /** Piloto assistido: importa ou substitui a conexão com o token da WABA informado. Nunca devolve token. */
    @PostMapping("/manual")
    public ConnectionView importManual(@Valid @RequestBody ManualRequest request) {
        ConnectionView view = connections.importManual(request);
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
