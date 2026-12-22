package com.agenda_api.bot;

public enum BotState {
    MENU,
    BOOK_SERVICE,
    BOOK_PROFESSIONAL,
    ASK_DATETIME,
    PICK_SLOT,
    CANCEL_PICK,
    RESCHEDULE_PICK,
    FAQ;

    public static BotState parse(String value) {
        try {
            return value == null ? MENU : valueOf(value);
        } catch (IllegalArgumentException e) {
            return MENU;
        }
    }
}
