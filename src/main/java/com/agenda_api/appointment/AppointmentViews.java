package com.agenda_api.appointment;

import com.agenda_api.appointment.AppointmentDtos.AppointmentView;
import com.agenda_api.appointment.AppointmentDtos.PublicAppointmentView;
import com.agenda_api.catalog.CatalogItem;
import com.agenda_api.catalog.CatalogItemRepository;
import com.agenda_api.appointment.AppointmentDtos.PaymentStatus;
import com.agenda_api.customer.Customer;
import com.agenda_api.customer.CustomerRepository;
import com.agenda_api.finance.Payment;
import com.agenda_api.finance.PaymentRepository;
import com.agenda_api.professional.Professional;
import com.agenda_api.professional.ProfessionalRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Monta as visões de agendamento buscando nomes de cliente, profissional e serviço em lote. */
@Component
public class AppointmentViews {

    private final CustomerRepository customers;
    private final ProfessionalRepository professionals;
    private final CatalogItemRepository items;
    private final PaymentRepository payments;

    public AppointmentViews(CustomerRepository customers, ProfessionalRepository professionals,
                            CatalogItemRepository items, PaymentRepository payments) {
        this.payments = payments;
        this.customers = customers;
        this.professionals = professionals;
        this.items = items;
    }

    public List<AppointmentView> staff(List<Appointment> list) {
        Map<UUID, Customer> c = byId(customers.findAllById(ids(list, Appointment::getCustomerId)), Customer::getId);
        Map<UUID, Professional> p = byId(professionals.findAllById(ids(list, Appointment::getProfessionalId)), Professional::getId);
        Map<UUID, CatalogItem> s = byId(items.findAllById(ids(list, Appointment::getServiceId)), CatalogItem::getId);
        Map<UUID, Payment> paid = byId(payments.findByAppointmentIdInAndSupersededAtIsNull(
                ids(list, Appointment::getId)), Payment::getAppointmentId);
        return list.stream().map(a -> {
            Payment payment = paid.get(a.getId());
            PaymentStatus paymentStatus = a.getStatus() != AppointmentStatus.COMPLETED ? null
                    : payment != null ? PaymentStatus.PAID : PaymentStatus.PENDING;
            return new AppointmentView(a.getId(), a.getStatus(), a.getStartAt(), a.getEndAt(),
                    a.getProfessionalId(), p.get(a.getProfessionalId()).getDisplayName(),
                    a.getCustomerId(), c.get(a.getCustomerId()).getName(), c.get(a.getCustomerId()).getPhone(),
                    a.getServiceId(), s.get(a.getServiceId()).getName(), a.getPriceCents(), a.isCountsAsAbsence(),
                    a.getSource(), paymentStatus, payment == null ? null : payment.getPaidCents(),
                    payment == null ? null : payment.getMethod(), a.isViaRotation());
        }).toList();
    }

    public List<PublicAppointmentView> customer(List<Appointment> list) {
        Map<UUID, Professional> p = byId(professionals.findAllById(ids(list, Appointment::getProfessionalId)), Professional::getId);
        Map<UUID, CatalogItem> s = byId(items.findAllById(ids(list, Appointment::getServiceId)), CatalogItem::getId);
        return list.stream().map(a -> new PublicAppointmentView(a.getId(), a.getStatus(), a.getStartAt(), a.getEndAt(),
                a.getProfessionalId(), p.get(a.getProfessionalId()).getDisplayName(), a.getServiceId(),
                s.get(a.getServiceId()).getName(), a.getPriceCents())).toList();
    }

    private static Collection<UUID> ids(List<Appointment> list, Function<Appointment, UUID> getter) {
        return list.stream().map(getter).distinct().toList();
    }

    private static <T> Map<UUID, T> byId(List<T> list, Function<T, UUID> id) {
        return list.stream().collect(Collectors.toMap(id, Function.identity()));
    }
}
