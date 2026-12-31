package com.agenda_api.whatsapp;

import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.Json;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.notification.WhatsAppTemplateConfig;
import com.agenda_api.whatsapp.MetaConfig.Mode;
import com.agenda_api.whatsapp.MetaGraphClient.MetaException;
import com.agenda_api.whatsapp.MetaGraphClient.RemoteTemplate;
import com.agenda_api.whatsapp.WhatsAppConnectionService.Credentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cria na WABA do estabelecimento os templates que o sistema usa e registra a situação de cada um.
 * Idempotente: template que já existe na Meta (mesmo nome e idioma) só tem o status atualizado.
 * A aprovação é da Meta e pode demorar; rode de novo para atualizar o status.
 */
@Service
public class WhatsAppTemplateService {

    public record TemplateView(String key, String name, String language, String category, String status,
                               String lastError, Instant checkedAt) {}

    /** Texto do corpo com {{n}} na mesma ordem dos parâmetros enviados pelo sistema, e um exemplo de cada. */
    record Definition(String key, String body, List<String> examples) {}

    private static final String VERIFICATION_MINUTES = "10";

    static final List<Definition> UTILITY = List.of(
            new Definition(WhatsAppTemplateConfig.BOOKING_CONFIRMED,
                    "Agendamento confirmado! {{2}} com {{3}} em {{4}} na {{1}}.",
                    List.of("Barbearia Central", "Corte", "Ana", "12/01 às 10:00")),
            new Definition(WhatsAppTemplateConfig.BOOKING_REMINDER,
                    "Lembrete: você tem {{2}} com {{3}} em {{4}} na {{1}}. Se não puder comparecer, cancele ou remarque com antecedência.",
                    List.of("Barbearia Central", "Corte", "Ana", "12/01 às 10:00")),
            new Definition(WhatsAppTemplateConfig.BOOKING_CANCELLED_BY_STAFF,
                    "Seu agendamento de {{2}} em {{3}} na {{1}} precisou ser cancelado. Horários disponíveis: {{4}}. Responda aqui para reagendar.",
                    List.of("Barbearia Central", "Corte", "12/01 às 10:00", "12/01 às 11:00, 12/01 às 14:00")),
            new Definition(WhatsAppTemplateConfig.BOOKING_CANCELLED_BY_CUSTOMER,
                    "Seu agendamento de {{1}} em {{2}} foi cancelado com sucesso.",
                    List.of("Corte", "12/01 às 10:00")),
            new Definition(WhatsAppTemplateConfig.BOOKING_RESCHEDULED,
                    "Remarcação confirmada! {{1}} foi alterado de {{2}} para {{3}}.",
                    List.of("Corte", "12/01 às 10:00", "13/01 às 15:00")),
            new Definition(WhatsAppTemplateConfig.CUSTOMER_BLOCKED,
                    "Você foi bloqueado(a) para novos agendamentos na {{1}} por faltas sem aviso. Para voltar a agendar, vá presencialmente ao estabelecimento no seu próximo atendimento.",
                    List.of("Barbearia Central")),
            new Definition(WhatsAppTemplateConfig.STAFF_BOOKING_CREATED,
                    "Novo agendamento: {{1}} - {{2}} em {{3}}.",
                    List.of("Maria", "Corte", "12/01 às 10:00")),
            new Definition(WhatsAppTemplateConfig.STAFF_BOOKING_CANCELLED_BY_CUSTOMER,
                    "Cancelamento: {{1}} cancelou {{2}} de {{3}}. Situação: {{4}}.",
                    List.of("Maria", "Corte", "12/01 às 10:00", "dentro da antecedência mínima")),
            new Definition(WhatsAppTemplateConfig.STAFF_BOOKING_RESCHEDULED,
                    "Remarcação: {{1}} mudou {{2}} de {{3}} para {{4}}.",
                    List.of("Maria", "Corte", "12/01 às 10:00", "13/01 às 15:00")));

    private static final Logger log = LoggerFactory.getLogger(WhatsAppTemplateService.class);

    private final WhatsAppTemplateRepository templates;
    private final WhatsAppConnectionService connections;
    private final MetaGraphClient graph;
    private final MetaConfig config;
    private final WhatsAppTemplateConfig names;
    private final Clock clock;

    public WhatsAppTemplateService(WhatsAppTemplateRepository templates, WhatsAppConnectionService connections,
                                   MetaGraphClient graph, MetaConfig config, WhatsAppTemplateConfig names, Clock clock) {
        this.templates = templates;
        this.connections = connections;
        this.graph = graph;
        this.config = config;
        this.names = names;
        this.clock = clock;
    }

    public List<TemplateView> list() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        return views();
    }

    public List<TemplateView> sync() {
        CurrentUser.requireRole(Role.OWNER);
        if (!connections.isActive()) throw ApiException.conflict("Conecte o WhatsApp antes de provisionar os templates");
        try {
            provision();
        } catch (MetaException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "A Meta recusou a consulta dos templates (" + e.getMessage() + ")");
        }
        return views();
    }

    /** Logo depois de conectar: a conexão já vale mesmo se os templates falharem; o dono sincroniza depois. */
    public void provisionAfterConnect() {
        try {
            if (connections.isActive()) provision();
        } catch (RuntimeException e) {
            log.warn("Templates do WhatsApp não provisionados após a conexão: {}", e.getMessage());
        }
    }

    private void provision() {
        Credentials credentials = config.mode() == Mode.REAL ? connections.credentials().orElse(null) : null;
        Map<String, RemoteTemplate> remote = credentials == null ? Map.of()
                : graph.templates(credentials.wabaId(), credentials.token());
        UUID tenantId = TenantContext.require();
        Map<String, WhatsAppTemplate> saved = templates.findAll().stream()
                .collect(Collectors.toMap(WhatsAppTemplate::getTemplateKey, Function.identity()));
        String language = names.language();

        List<String> keys = new java.util.ArrayList<>(List.of(WhatsAppTemplateConfig.VERIFICATION_CODE));
        UTILITY.forEach(d -> keys.add(d.key()));

        for (String key : keys) {
            String name = names.templateName(key);
            String status;
            String id = null;
            String error = null;
            if (credentials == null) {
                status = "SIMULATED";
            } else if (remote.containsKey(name + "|" + language)) {
                RemoteTemplate existing = remote.get(name + "|" + language);
                status = existing.status();
                id = existing.id();
            } else {
                try {
                    RemoteTemplate created = graph.createTemplate(credentials.wabaId(), credentials.token(),
                            creationBody(key, name, language));
                    status = created.status();
                    id = created.id();
                } catch (MetaException e) {
                    status = "ERROR";
                    error = e.getMessage();
                }
            }
            WhatsAppTemplate row = saved.getOrDefault(key, new WhatsAppTemplate(tenantId, key));
            row.record(name, language, WhatsAppTemplateConfig.VERIFICATION_CODE.equals(key) ? "AUTHENTICATION" : "UTILITY",
                    status, id, error, clock.instant());
            templates.save(row);
        }
        templates.flush();
    }

    /** Corpo do POST /{waba}/message_templates. O de autenticação usa o formato fixo da Meta com botão de copiar. */
    static String creationBody(String key, String name, String language) {
        String head = "{\"name\":\"" + Json.escape(name) + "\",\"language\":\"" + Json.escape(language) + "\",";
        if (WhatsAppTemplateConfig.VERIFICATION_CODE.equals(key)) {
            return head + "\"category\":\"AUTHENTICATION\",\"components\":["
                    + "{\"type\":\"BODY\",\"add_security_recommendation\":true},"
                    + "{\"type\":\"FOOTER\",\"code_expiration_minutes\":" + VERIFICATION_MINUTES + "},"
                    + "{\"type\":\"BUTTONS\",\"buttons\":[{\"type\":\"OTP\",\"otp_type\":\"COPY_CODE\"}]}]}";
        }
        Definition d = UTILITY.stream().filter(u -> u.key().equals(key)).findFirst().orElseThrow();
        String examples = d.examples().stream().map(e -> "\"" + Json.escape(e) + "\"").collect(Collectors.joining(","));
        return head + "\"category\":\"UTILITY\",\"components\":[{\"type\":\"BODY\",\"text\":\"" + Json.escape(d.body())
                + "\",\"example\":{\"body_text\":[[" + examples + "]]}}]}";
    }

    private List<TemplateView> views() {
        return templates.findAllByOrderByTemplateKeyAsc().stream()
                .map(t -> new TemplateView(t.getTemplateKey(), t.getName(), t.getLanguage(), t.getCategory(),
                        t.getStatus(), t.getLastError(), t.getCheckedAt())).toList();
    }
}
