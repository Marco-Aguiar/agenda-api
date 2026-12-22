package com.agenda_api.notification;

public interface EmailSender {

    void send(String to, String subject, String body);
}
