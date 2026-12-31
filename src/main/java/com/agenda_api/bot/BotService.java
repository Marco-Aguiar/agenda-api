package com.agenda_api.bot;

import com.agenda_api.appointment.AppointmentDtos.CancelResult;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.appointment.AppointmentService;
import com.agenda_api.appointment.AppointmentSource;
import com.agenda_api.appointment.Appointment;
import com.agenda_api.appointment.AvailabilityService;
import com.agenda_api.appointment.BookingService;
import com.agenda_api.catalog.CatalogDtos.CatalogItemView;
import com.agenda_api.catalog.CatalogService;
import com.agenda_api.common.Text;
import com.agenda_api.common.error.ApiException;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerService;
import com.agenda_api.notification.MessageTemplates;
import com.agenda_api.professional.AgendaSourceService;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import com.agenda_api.professional.ServiceOffer;
import com.agenda_api.professional.ServiceOfferRepository;
import com.agenda_api.scheduling.SlotFinder;
import com.agenda_api.tenant.Tenant;
import com.agenda_api.tenant.TenantService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Conversa do bot de WhatsApp: menus guiados para agendar, ver, cancelar e remarcar, e dúvidas respondidas
 * pelo FaqAnswerer. O celular vem do próprio WhatsApp, então não há verificação por código.
 */
@Service
public class BotService {

    private static final String ANY = "ANY";

    private final TenantService tenants;
    private final CatalogService catalog;
    private final ProfessionalRepository professionals;
    private final ServiceOfferRepository offers;
    private final AvailabilityService availability;
    private final BookingService booking;
    private final AppointmentService appointments;
    private final CustomerService customers;
    private final BotSessionRepository sessions;
    private final FaqAnswerer faq;
    private final AgendaSourceService agendaSources;
    private final Clock clock;

    public BotService(TenantService tenants, CatalogService catalog, ProfessionalRepository professionals,
                      ServiceOfferRepository offers, AvailabilityService availability, BookingService booking,
                      AppointmentService appointments, CustomerService customers, BotSessionRepository sessions,
                      FaqAnswerer faq, AgendaSourceService agendaSources, Clock clock) {
        this.agendaSources = agendaSources;
        this.tenants = tenants;
        this.catalog = catalog;
        this.professionals = professionals;
        this.offers = offers;
        this.availability = availability;
        this.booking = booking;
        this.appointments = appointments;
        this.customers = customers;
        this.sessions = sessions;
        this.faq = faq;
        this.clock = clock;
    }

    /** Estado da conversa durante o processamento de UMA mensagem. */
    private static final class Ctx {
        final Tenant tenant;
        final ZoneId zone;
        final String phone;
        final String profileName;
        final SessionData data;
        BotState state;
        final List<String> replies = new ArrayList<>();

        Ctx(Tenant tenant, String phone, String profileName, SessionData data, BotState state) {
            this.tenant = tenant;
            this.zone = ZoneId.of(tenant.getTimezone());
            this.phone = phone;
            this.profileName = profileName;
            this.data = data;
            this.state = state;
        }
    }

    /**
     * Processa uma mensagem do cliente e devolve as respostas, na ordem. O TenantContext já está definido.
     * Propositalmente SEM @Transactional: cada chamada aos serviços roda na própria transação, então um erro de
     * negócio (horário ocupado, cliente bloqueado) desfaz só aquela operação, e a conversa continua normalmente.
     */
    public List<String> handle(String phone, String profileName, String text) {
        Tenant tenant = tenants.current();
        BotSession session = sessions.findByPhone(phone)
                .orElseGet(() -> new BotSession(tenant.getId(), phone, clock.instant()));
        Ctx ctx = new Ctx(tenant, phone, profileName, SessionData.decode(session.getData()), BotState.parse(session.getState()));
        String input = text == null ? "" : text.trim();

        try {
            if (input.isEmpty() || isMenuWord(input)) {
                toMenu(ctx);
            } else {
                switch (ctx.state) {
                    case MENU -> onMenu(ctx, input);
                    case BOOK_SERVICE -> onService(ctx, input);
                    case BOOK_PROFESSIONAL -> onProfessional(ctx, input);
                    case ASK_DATETIME -> onDateTime(ctx, input);
                    case PICK_SLOT -> onSlot(ctx, input);
                    case CANCEL_PICK -> onCancel(ctx, input);
                    case RESCHEDULE_PICK -> onReschedulePick(ctx, input);
                    case FAQ -> ctx.replies.add(faq.answer(input));
                }
            }
        } catch (ApiException e) {
            ctx.replies.add(e.getMessage());
            ctx.data.clear();
            ctx.state = BotState.MENU;
            ctx.replies.add("Digite *menu* para ver as opções.");
        }

        session.update(ctx.state, ctx.data.encode(), clock.instant());
        sessions.save(session);
        return ctx.replies;
    }

    // ------------------------------------------------------------------ menu

    private static boolean isMenuWord(String input) {
        String t = Text.normalize(input);
        return t.equals("menu") || t.equals("oi") || t.equals("ola") || t.equals("inicio") || t.equals("0")
                || t.equals("bom dia") || t.equals("boa tarde") || t.equals("boa noite");
    }

    private void toMenu(Ctx ctx) {
        ctx.data.clear();
        ctx.state = BotState.MENU;
        ctx.replies.add("Olá! Sou o assistente da *" + ctx.tenant.getName() + "*. Como posso ajudar?\n"
                + "1 - Agendar\n2 - Meus agendamentos\n3 - Cancelar agendamento\n4 - Remarcar agendamento\n"
                + "5 - Dúvidas (preços, horários, endereço)\n\nDigite *menu* a qualquer momento para voltar.");
    }

    private void onMenu(Ctx ctx, String input) {
        switch (number(input)) {
            case 1 -> startBooking(ctx);
            case 2 -> showAppointments(ctx);
            case 3 -> startPickAppointment(ctx, BotState.CANCEL_PICK, "Qual agendamento você quer cancelar?");
            case 4 -> startPickAppointment(ctx, BotState.RESCHEDULE_PICK, "Qual agendamento você quer remarcar?");
            case 5 -> {
                ctx.state = BotState.FAQ;
                ctx.replies.add("Pode perguntar sobre preços, horário de funcionamento, endereço ou contato. "
                        + "Digite *menu* para voltar.");
            }
            default -> toMenu(ctx);
        }
    }

    // ------------------------------------------------------------- agendar

    private void startBooking(Ctx ctx) {
        Map<UUID, Integer> minPrice = activeOffers().stream()
                .collect(Collectors.toMap(ServiceOffer::getServiceId, ServiceOffer::getPriceCents, Math::min));
        List<CatalogItemView> items = catalog.list(true).stream().filter(i -> minPrice.containsKey(i.id())).toList();
        if (items.isEmpty()) {
            ctx.replies.add("Ainda não há serviços disponíveis para agendamento. Digite *menu* para voltar.");
            return;
        }
        ctx.data.clear();
        ctx.data.putList("list", items.stream().map(i -> i.id().toString()).toList(), ",");
        ctx.state = BotState.BOOK_SERVICE;
        StringBuilder sb = new StringBuilder("Qual serviço você quer?\n");
        for (int i = 0; i < items.size(); i++) {
            sb.append(i + 1).append(" - ").append(items.get(i).name()).append(" (a partir de ")
                    .append(MessageTemplates.money(minPrice.get(items.get(i).id()))).append(")\n");
        }
        ctx.replies.add(sb.toString().trim());
    }

    private void onService(Ctx ctx, String input) {
        UUID itemId = pickId(ctx, input);
        if (itemId == null) return;
        ctx.data.put("item", itemId.toString());

        Map<UUID, Professional> active = professionals.findByActiveTrueOrderByDisplayNameAsc().stream()
                .collect(Collectors.toMap(Professional::getId, Function.identity()));
        List<ServiceOffer> forItem = activeOffers().stream().filter(o -> o.getServiceId().equals(itemId))
                .filter(o -> active.containsKey(o.getProfessionalId()))
                .sorted((a, b) -> active.get(a.getProfessionalId()).getDisplayName()
                        .compareTo(active.get(b.getProfessionalId()).getDisplayName())).toList();
        ctx.data.putList("list", forItem.stream().map(o -> o.getProfessionalId().toString()).toList(), ",");
        ctx.state = BotState.BOOK_PROFESSIONAL;
        StringBuilder sb = new StringBuilder("Com qual profissional?\n0 - Qualquer disponível\n");
        for (int i = 0; i < forItem.size(); i++) {
            ServiceOffer o = forItem.get(i);
            sb.append(i + 1).append(" - ").append(active.get(o.getProfessionalId()).getDisplayName()).append(" (")
                    .append(MessageTemplates.money(o.getPriceCents())).append(", ").append(o.getDurationMin()).append(" min)\n");
        }
        ctx.replies.add(sb.toString().trim());
    }

    private void onProfessional(Ctx ctx, String input) {
        if (Text.normalize(input).equals("qualquer") || number(input) == 0) {
            ctx.data.put("prof", ANY);
        } else {
            UUID id = pickId(ctx, input);
            if (id == null) return;
            ctx.data.put("prof", id.toString());
        }
        askDateTime(ctx);
    }

    private void askDateTime(Ctx ctx) {
        ctx.state = BotState.ASK_DATETIME;
        ctx.replies.add("Para quando? Escreva o dia e a hora. Exemplos: *amanhã 10:00*, *sexta 14h30*, *15/03 9:00*.");
    }

    private void onDateTime(Ctx ctx, String input) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ctx.zone);
        Optional<LocalDateTime> parsed = BotDateParser.parse(input, today);
        if (parsed.isEmpty()) {
            ctx.replies.add("Não entendi a data e a hora. Tente assim: *amanhã 10:00* ou *15/03 14:30*.");
            return;
        }
        Instant requested = parsed.get().atZone(ctx.zone).toInstant();
        UUID itemId = UUID.fromString(ctx.data.get("item"));
        String prof = ctx.data.get("prof");
        UUID preferred = prof == null || prof.equals(ANY) ? null : UUID.fromString(prof);

        SlotFinder.Result result = availability.search(itemId, preferred, requested);
        List<SlotFinder.Slot> options = result.available() ? List.of(result.exact()) : result.suggestions();
        if (options.isEmpty()) {
            ctx.replies.add("Não encontrei horários livres a partir desse momento. Tente outra data, ou digite *menu*.");
            return;
        }
        Map<UUID, String> names = professionals.findAllById(options.stream().map(SlotFinder.Slot::professionalId).distinct().toList())
                .stream().collect(Collectors.toMap(Professional::getId, Professional::getDisplayName));
        ctx.data.putList("opts", options.stream().map(s -> s.professionalId() + "|" + s.start()).toList(), ";");
        ctx.state = BotState.PICK_SLOT;

        StringBuilder sb = new StringBuilder(result.available()
                ? "Esse horário está livre! Confirma?\n" : "Esse horário não está livre. Estas são as próximas opções:\n");
        for (int i = 0; i < options.size(); i++) {
            SlotFinder.Slot s = options.get(i);
            sb.append(i + 1).append(" - ").append(MessageTemplates.when(s.start(), ctx.zone));
            // Sem preferência, o profissional é definido pelo rodízio ao agendar: não prometemos um nome aqui.
            if (preferred != null) sb.append(" com ").append(names.get(s.professionalId()));
            sb.append("\n");
        }
        sb.append("0 - Informar outra data e hora");
        ctx.replies.add(sb.toString());
    }

    private void onSlot(Ctx ctx, String input) {
        if (number(input) == 0) {
            askDateTime(ctx);
            return;
        }
        List<String> options = ctx.data.getList("opts", ";");
        int n = number(input);
        if (n < 1 || n > options.size()) {
            ctx.replies.add("Escolha uma das opções acima, ou digite *0* para informar outra data e hora.");
            return;
        }
        String[] parts = options.get(n - 1).split("\\|");
        Instant start = Instant.parse(parts[1]);
        String prof = ctx.data.get("prof");
        // "Qualquer profissional": vai nulo para o rodízio escolher (e contar a vez) na confirmação.
        UUID professionalId = prof == null || prof.equals(ANY) ? null : UUID.fromString(parts[0]);
        UUID itemId = UUID.fromString(ctx.data.get("item"));
        Customer customer = customers.findOrCreate(ctx.profileName, null, ctx.phone);

        String when = MessageTemplates.when(start, ctx.zone);
        if (ctx.data.has("appt")) {
            appointments.reschedule(customer.getId(), UUID.fromString(ctx.data.get("appt")), start,
                    UUID.fromString(parts[0]), false);
            ctx.replies.add("Remarcado para *" + when + "*. Até lá!");
        } else {
            Appointment a = booking.placeConfirmed(customer, itemId, professionalId, start, AppointmentSource.WHATSAPP, null);
            String service = catalog.require(itemId).getName();
            String professional = professionals.findById(a.getProfessionalId()).map(Professional::getDisplayName).orElse("");
            ctx.replies.add("Agendado! *" + service + "* com " + professional + " em *" + when
                    + "*. Você receberá um lembrete antes do horário.");
        }
        ctx.data.clear();
        ctx.state = BotState.MENU;
        ctx.replies.add("Digite *menu* para ver as opções.");
    }

    // -------------------------------------------------- ver, cancelar, remarcar

    private void showAppointments(Ctx ctx) {
        Customer customer = customers.findByPhone(ctx.phone);
        List<PublicAppointmentView> list = customer == null ? List.of() : appointments.upcomingForCustomer(customer.getId());
        if (list.isEmpty()) {
            ctx.replies.add("Você não tem agendamentos. Digite *1* para agendar.");
            return;
        }
        ctx.replies.add("Seus agendamentos:\n" + describe(list, ctx.zone) + "\nDigite *menu* para voltar.");
    }

    private void startPickAppointment(Ctx ctx, BotState next, String question) {
        Customer customer = customers.findByPhone(ctx.phone);
        List<PublicAppointmentView> list = customer == null ? List.of() : appointments.upcomingForCustomer(customer.getId());
        if (list.isEmpty()) {
            ctx.replies.add("Você não tem agendamentos para alterar. Digite *menu* para voltar.");
            return;
        }
        ctx.data.clear();
        ctx.data.putList("list", list.stream().map(a -> a.id().toString()).toList(), ",");
        ctx.state = next;
        ctx.replies.add(question + "\n" + describe(list, ctx.zone) + "0 - Voltar ao menu");
    }

    private void onCancel(Ctx ctx, String input) {
        UUID id = pickId(ctx, input);
        if (id == null) return;
        Customer customer = customers.findByPhone(ctx.phone);
        CancelResult result = appointments.cancelByCustomer(customer.getId(), id);
        ctx.replies.add("Agendamento cancelado."
                + (result.countedAsAbsence() ? " Como foi fora da antecedência mínima, ele conta como falta." : ""));
        ctx.data.clear();
        ctx.state = BotState.MENU;
        ctx.replies.add("Digite *menu* para ver as opções.");
    }

    private void onReschedulePick(Ctx ctx, String input) {
        UUID id = pickId(ctx, input);
        if (id == null) return;
        Customer customer = customers.findByPhone(ctx.phone);
        PublicAppointmentView chosen = appointments.upcomingForCustomer(customer.getId()).stream()
                .filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Agendamento não encontrado"));
        ctx.data.clear();
        ctx.data.put("appt", id.toString());
        ctx.data.put("item", chosen.serviceId().toString());
        ctx.data.put("prof", chosen.professionalId().toString());
        askDateTime(ctx);
    }

    // ---------------------------------------------------------------- apoio

    private List<ServiceOffer> activeOffers() {
        // Profissional sem fonte da agenda não é oferecido no bot.
        java.util.Set<UUID> eligible = agendaSources.eligibleIds();
        return offers.findAll().stream().filter(ServiceOffer::isActive)
                .filter(o -> eligible.contains(o.getProfessionalId())).toList();
    }

    /** Número digitado pelo cliente, ou -1. */
    private static int number(String input) {
        String digits = input.trim();
        if (!digits.matches("\\d{1,3}")) return -1;
        return Integer.parseInt(digits);
    }

    /** Escolhe um id da lista guardada na sessão. Se a escolha for inválida, responde e devolve null. */
    private UUID pickId(Ctx ctx, String input) {
        List<String> ids = ctx.data.getList("list", ",");
        int n = number(input);
        if (n < 1 || n > ids.size()) {
            ctx.replies.add("Escolha um dos números da lista, ou digite *menu* para voltar.");
            return null;
        }
        return UUID.fromString(ids.get(n - 1));
    }

    private static String describe(List<PublicAppointmentView> list, ZoneId zone) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            PublicAppointmentView a = list.get(i);
            sb.append(i + 1).append(" - ").append(a.serviceName()).append(" com ").append(a.professionalName())
                    .append(" em ").append(MessageTemplates.when(a.startAt(), zone)).append("\n");
        }
        return sb.toString();
    }
}
