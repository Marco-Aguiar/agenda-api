package com.agenda_api.customer;

import java.util.UUID;

public record CustomerResponse(
        UUID id,
        String name,
        String email,
        String phone,
        boolean phoneVerified,
        int absenceCount,
        AbsenceLevel absenceLevel,
        boolean blocked) {

    public static CustomerResponse from(Customer c, AbsenceLevel level, boolean blocked) {
        return new CustomerResponse(c.getId(), c.getName(), c.getEmail(), c.getPhone(),
                c.getPhoneVerifiedAt() != null, c.getAbsenceCount(), level, blocked);
    }
}
