package com.agenda_api.whatsapp;

import com.agenda_api.auth.AuthPrincipal;
import com.agenda_api.auth.CurrentUser;
import com.agenda_api.auth.Role;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.common.tenant.TenantContext;
import com.agenda_api.whatsapp.MetaConfig.Mode;
import com.agenda_api.whatsapp.MetaGraphClient.MetaException;
import com.agenda_api.whatsapp.WhatsAppConnection.Source;
import com.agenda_api.whatsapp.WhatsAppConnection.Status;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Conexão do WhatsApp Business de cada estabelecimento: pelo Embedded Signup da Meta ou, no piloto
 * assistido, pela importação manual da credencial da WABA do próprio estabelecimento.
 *
 * Sem @Transactional de propósito: as chamadas à Meta não seguram transação, e a falha de uma etapa
 * precisa ficar gravada (status ERROR com o token cifrado) para o "reconectar" repetir só o que faltou.
 */
@Service
public class WhatsAppConnectionService {

    /** Ids vão no caminho das chamadas à Graph API: só dígitos. */
    private static final Pattern META_ID = Pattern.compile("\\d{5,32}");
    private static final Pattern PIN = Pattern.compile("\\d{6}");
    /** ASCII visível, sem espaço e sem "|": token de app ("id|segredo") não é credencial de estabelecimento. */
    private static final Pattern ACCESS_TOKEN = Pattern.compile("[\\x21-\\x7E&&[^|]]{20,1024}");
    private static final Pattern DISPLAY_PHONE = Pattern.compile("[+\\d ()-]{5,32}");
    private static final Logger log = LoggerFactory.getLogger(WhatsAppConnectionService.class);

    /**
     * code: código temporário devolvido pelo Embedded Signup. wabaId, phoneNumberId e businessId: os ids que o
     * Embedded Signup entrega ao navegador. pin: opcional, 6 dígitos; informe se o número já tem verificação em
     * duas etapas (sem ele a API gera um e guarda cifrado).
     */
    public record ConnectRequest(@Size(max = 2048) String code, @Size(max = 32) String wabaId,
                                 @Size(max = 32) String phoneNumberId, @Size(max = 32) String businessId,
                                 @Size(max = 6) String pin) {}

    /**
     * Importação manual (piloto assistido). accessToken: token da WABA do estabelecimento, conferido na Meta
     * antes de valer. pin: opcional; só com ele a API registra o número (e ele vira o PIN da verificação em
     * duas etapas). displayPhoneNumber: opcional, usado só se a Meta não devolver o número de exibição.
     */
    public record ManualRequest(@Size(max = 32) String wabaId, @Size(max = 32) String phoneNumberId,
                                @Size(max = 1024) String accessToken, @Size(max = 32) String displayPhoneNumber,
                                @Size(max = 32) String businessId, @Size(max = 6) String pin) {
        @Override
        public String toString() { // nunca o token nem o PIN
            return "ManualRequest[wabaId=" + wabaId + ", phoneNumberId=" + phoneNumberId + "]";
        }
    }

    /** O que o frontend precisa para abrir o Embedded Signup (FB.login com config_id). Não é segredo. */
    public record Signup(String appId, String configId, String graphApiVersion) {}

    /**
     * status: NOT_CONNECTED, CONNECTED, ERROR ou DISCONNECTED. active: é o que a prontidão WHATSAPP usa.
     * source: EMBEDDED_SIGNUP ou MANUAL (nulo se nunca conectou). importedBy/importedAt: só na importação manual.
     */
    public record ConnectionView(String status, Mode mode, boolean active, boolean simulated, Source source,
                                 UUID importedBy, Instant importedAt, Instant webhookSubscribedAt,
                                 String webhookError, String wabaId,
                                 String phoneNumberId, String displayPhoneNumber, String businessId,
                                 List<String> scopes, Instant connectedAt, Instant updatedAt, Instant disconnectedAt,
                                 String lastError, Signup signup) {}

    public record Credentials(String token, String wabaId, String phoneNumberId) {}

    private final WhatsAppConnectionRepository connections;
    private final MetaGraphClient graph;
    private final MetaConfig config;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public WhatsAppConnectionService(WhatsAppConnectionRepository connections, MetaGraphClient graph, MetaConfig config,
                                     Clock clock) {
        this.connections = connections;
        this.graph = graph;
        this.config = config;
        this.clock = clock;
    }

    public ConnectionView status() {
        CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        return view(connections.findById(TenantContext.require()).orElse(null));
    }

    /** Conexão ativa e válida para o modo atual. Conexão simulada não vale fora do modo simulado. */
    public boolean isActive() {
        return connections.findById(TenantContext.require()).filter(this::active).isPresent();
    }

    /** Token e número do estabelecimento atual para enviar de verdade. Vazio se não houver conexão real ativa. */
    public Optional<Credentials> credentials() {
        return connections.findById(TenantContext.require())
                .filter(c -> c.getStatus() == Status.CONNECTED && !c.isSimulated() && c.getAccessTokenEnc() != null)
                .map(c -> new Credentials(TokenCipher.decrypt(config.tokenKey(), c.getAccessTokenEnc()),
                        c.getWabaId(), c.getPhoneNumberId()));
    }

    /** Finaliza o Embedded Signup: troca o código pelo token, assina o webhook da WABA e registra o número. */
    public ConnectionView connect(ConnectRequest r) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        Mode mode = usableMode();
        if (r == null) throw ApiException.badRequest("Informe os dados devolvidos pelo Embedded Signup");
        String wabaId = metaId(r.wabaId(), "wabaId");
        String phoneNumberId = metaId(r.phoneNumberId(), "phoneNumberId");
        String businessId = blank(r.businessId()) ? null : metaId(r.businessId(), "businessId");
        String pin = pin(r.pin());
        WhatsAppConnection c = current();

        if (mode == Mode.SIMULATED) {
            c.target(wabaId, phoneNumberId, businessId, null, true, Source.EMBEDDED_SIGNUP);
            c.connected(me.subjectId(), clock.instant());
            return view(save(c));
        }
        if (blank(r.code())) throw ApiException.badRequest("Informe o código devolvido pelo Embedded Signup");
        String token;
        try {
            token = graph.exchangeCode(r.code().trim());
        } catch (MetaException e) {
            // Nada é gravado: uma conexão que já funcionava continua como estava.
            throw new ApiException(HttpStatus.BAD_GATEWAY, "A Meta recusou o código do Embedded Signup (" + e.getMessage() + ")");
        }
        c.target(wabaId, phoneNumberId, businessId, TokenCipher.encrypt(config.tokenKey(), token), false,
                Source.EMBEDDED_SIGNUP);
        return view(setUp(c, token, pin, me.subjectId()));
    }

    /**
     * Importa (ou substitui) a conexão com a credencial informada à mão. O token só é guardado, cifrado,
     * depois de a Meta confirmar que ele acessa a WABA e que o número pertence a ela.
     */
    public ConnectionView importManual(ManualRequest r) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER, Role.MANAGER);
        Mode mode = usableMode();
        if (r == null) throw ApiException.badRequest("Informe wabaId, phoneNumberId e accessToken");
        String wabaId = metaId(r.wabaId(), "wabaId");
        String phoneNumberId = metaId(r.phoneNumberId(), "phoneNumberId");
        String businessId = blank(r.businessId()) ? null : metaId(r.businessId(), "businessId");
        String pin = pin(r.pin());
        String display = blank(r.displayPhoneNumber()) ? null : r.displayPhoneNumber().trim();
        if (display != null && !DISPLAY_PHONE.matcher(display).matches()) {
            throw ApiException.badRequest("Campo 'displayPhoneNumber' inválido: use só dígitos, espaço, +, - e parênteses");
        }
        WhatsAppConnection c = current();
        Instant now = clock.instant();

        if (mode == Mode.SIMULATED) {
            c.target(wabaId, phoneNumberId, businessId, null, true, Source.MANUAL);
            c.imported(me.subjectId(), now, display);
            c.connected(me.subjectId(), now);
            return view(save(c));
        }
        String token = r.accessToken() == null ? "" : r.accessToken().trim();
        if (!ACCESS_TOKEN.matcher(token).matches()) { // a mensagem não repete o valor recebido
            throw ApiException.badRequest("Campo 'accessToken' inválido: informe o token de acesso da WABA do "
                    + "estabelecimento (token de app não é aceito)");
        }
        try {
            graph.displayPhoneNumber(wabaId, phoneNumberId, token);
        } catch (MetaException e) {
            // Token reprovado não é guardado, e uma conexão que já funcionava continua como estava.
            if (c.getStatus() != Status.CONNECTED) {
                c.target(wabaId, phoneNumberId, businessId, null, false, Source.MANUAL);
                c.imported(me.subjectId(), now, display);
                c.failed(e.getMessage(), now);
                save(c);
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "A Meta recusou a credencial informada (" + e.getMessage() + ")");
        }
        c.target(wabaId, phoneNumberId, businessId, TokenCipher.encrypt(config.tokenKey(), token), false, Source.MANUAL);
        c.imported(me.subjectId(), now, display);
        return view(setUp(c, token, pin, me.subjectId()));
    }

    /**
     * Com code: igual a conectar. Sem code: repete, com o token já guardado, as etapas na Meta (útil depois
     * de um erro ou para reassinar o webhook). Informe pin para forçar um novo registro do número.
     */
    public ConnectionView reconnect(ConnectRequest r) {
        AuthPrincipal me = CurrentUser.requireRole(Role.OWNER);
        if (r != null && !blank(r.code())) return connect(r);
        Mode mode = usableMode();
        WhatsAppConnection c = connections.findById(TenantContext.require()).orElse(null);
        if (c == null || c.getPhoneNumberId() == null || (mode == Mode.REAL && c.getAccessTokenEnc() == null)) {
            throw ApiException.conflict("Não há credencial guardada para reconectar. Refaça a conexão");
        }
        if (mode == Mode.SIMULATED) {
            c.target(c.getWabaId(), c.getPhoneNumberId(), c.getBusinessId(), null, true, c.getSource());
            c.connected(me.subjectId(), clock.instant());
            return view(save(c));
        }
        String token = TokenCipher.decrypt(config.tokenKey(), c.getAccessTokenEnc());
        return view(setUp(c, token, r == null ? null : pin(r.pin()), me.subjectId()));
    }

    /** Revogação local: apaga token e PIN e para de enviar e de receber por este número. Idempotente. */
    public ConnectionView disconnect() {
        CurrentUser.requireRole(Role.OWNER);
        WhatsAppConnection c = connections.findById(TenantContext.require()).orElse(null);
        if (c == null) return view(null);
        c.disconnected(clock.instant());
        return view(connections.saveAndFlush(c));
    }

    /** A Meta recusou o token no envio: a conexão deixa de contar como válida até reconectar. */
    public void markCredentialRejected() {
        connections.findById(TenantContext.require()).filter(c -> c.getStatus() == Status.CONNECTED).ifPresent(c -> {
            c.failed("A Meta recusou a credencial do WhatsApp. Reconecte o número", clock.instant());
            connections.saveAndFlush(c);
        });
    }

    /**
     * Etapas na Meta, todas repetíveis: validar o número, assinar o webhook, registrar e ler permissões.
     * Na conexão manual o número já opera na Cloud API: a falha da assinatura do webhook fica registrada sem
     * derrubar a conexão, e o número só é registrado se pedirem com um PIN.
     */
    private WhatsAppConnection setUp(WhatsAppConnection c, String token, String requestedPin, UUID userId) {
        boolean manual = c.getSource() == Source.MANUAL;
        try {
            String display = graph.displayPhoneNumber(c.getWabaId(), c.getPhoneNumberId(), token);
            if (display != null) c.setDisplayPhoneNumber(display);
            try {
                graph.subscribeApp(c.getWabaId(), token);
                c.webhook(clock.instant(), null);
            } catch (MetaException e) {
                c.webhook(null, e.getMessage());
                if (!manual) throw e;
            }
            // Número já registrado por nós não é registrado de novo, a não ser que peçam com um PIN.
            if (requestedPin != null || (!manual && c.getPhoneRegisteredAt() == null)) {
                String pin = requestedPin != null ? requestedPin
                        : c.getRegistrationPinEnc() != null ? TokenCipher.decrypt(config.tokenKey(), c.getRegistrationPinEnc())
                        : String.format("%06d", random.nextInt(1_000_000));
                c.setRegistrationPinEnc(TokenCipher.encrypt(config.tokenKey(), pin));
                graph.registerPhone(c.getPhoneNumberId(), token, pin);
                c.setPhoneRegisteredAt(clock.instant());
            }
        } catch (MetaException e) {
            c.failed(e.getMessage(), clock.instant());
            save(c);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "A Meta recusou a conexão do WhatsApp (" + e.getMessage() + ")");
        }
        try {
            c.setScopes(String.join(" ", graph.scopes(token)));
        } catch (MetaException e) {
            log.warn("Não foi possível ler as permissões do token do WhatsApp: {}", e.getMessage()); // informativo
        }
        c.connected(userId, clock.instant());
        return save(c);
    }

    private WhatsAppConnection save(WhatsAppConnection c) {
        try {
            return connections.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Este número de WhatsApp já está conectado a outro estabelecimento");
        }
    }

    private WhatsAppConnection current() {
        UUID tenantId = TenantContext.require();
        return connections.findById(tenantId).orElseGet(() -> new WhatsAppConnection(tenantId));
    }

    private Mode usableMode() {
        if (config.mode() == Mode.UNAVAILABLE) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "A integração com a Meta não está configurada neste ambiente");
        }
        return config.mode();
    }

    private boolean active(WhatsAppConnection c) {
        return c.getStatus() == Status.CONNECTED
                && (config.mode() == Mode.SIMULATED || (config.mode() == Mode.REAL && !c.isSimulated()));
    }

    private ConnectionView view(WhatsAppConnection c) {
        Signup signup = new Signup(config.appId(), config.configId(), config.apiVersion());
        if (c == null) {
            return new ConnectionView("NOT_CONNECTED", config.mode(), false, false, null, null, null, null, null,
                    null, null, null, null, List.of(),
                    null, null, null, null, signup);
        }
        return new ConnectionView(c.getStatus().name(), config.mode(), active(c), c.isSimulated(), c.getSource(),
                c.getImportedBy(), c.getImportedAt(), c.getWebhookSubscribedAt(), c.getWebhookError(), c.getWabaId(),
                c.getPhoneNumberId(), c.getDisplayPhoneNumber(), c.getBusinessId(),
                blank(c.getScopes()) ? List.of() : List.of(c.getScopes().split(" ")), c.getConnectedAt(),
                c.getUpdatedAt(), c.getDisconnectedAt(), c.getLastError(), signup);
    }

    private static String metaId(String value, String field) {
        if (value == null || !META_ID.matcher(value.trim()).matches()) {
            throw ApiException.badRequest("Campo '" + field + "' inválido: use o id numérico devolvido pela Meta");
        }
        return value.trim();
    }

    private static String pin(String value) {
        if (blank(value)) return null;
        if (!PIN.matcher(value.trim()).matches()) throw ApiException.badRequest("O PIN precisa ter 6 dígitos");
        return value.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
