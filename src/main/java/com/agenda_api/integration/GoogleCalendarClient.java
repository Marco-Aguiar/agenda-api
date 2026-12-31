package com.agenda_api.integration;

import com.agenda_api.common.LogMask;
import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.ClientParametersAuthentication;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.CredentialRefreshListener;
import com.google.api.client.auth.oauth2.TokenErrorResponse;
import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.DateTime;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.model.Event;
import com.google.api.services.calendar.model.EventAttendee;
import com.google.api.services.calendar.model.EventDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

@Component
public class GoogleCalendarClient {

    private static final Logger log = LoggerFactory.getLogger(GoogleCalendarClient.class);
    private static final String CALENDAR_ID = "primary";
    private static final String APP_NAME = "Agenda App";

    private final GoogleCalendarService calendarService;

    public GoogleCalendarClient(GoogleCalendarService calendarService) {
        this.calendarService = calendarService;
    }

    public String createEvent(java.util.UUID professionalId, String summary, String description,
                              Instant start, Instant end, String timezone,
                              String customerName, String customerEmail) {
        Calendar calendar = buildCalendar(professionalId);
        if (calendar == null) return null;

        Event event = new Event()
                .setSummary(summary)
                .setDescription(description);

        ZoneId zone = ZoneId.of(timezone);
        event.setStart(toEventDateTime(start, zone));
        event.setEnd(toEventDateTime(end, zone));

        if (customerEmail != null && !customerEmail.isBlank()) {
            event.setAttendees(List.of(new EventAttendee()
                    .setDisplayName(customerName)
                    .setEmail(customerEmail)));
        }

        try {
            Event created = calendar.events().insert(CALENDAR_ID, event)
                    .setSendUpdates("none")
                    .execute();
            return created.getId();
        } catch (IOException e) {
            log.warn("Falha ao criar evento no Google Calendar para profissional {}: {}", professionalId, LogMask.scrub(e.getMessage()));
            return null;
        }
    }

    public void cancelEvent(java.util.UUID professionalId, String googleEventId) {
        if (googleEventId == null) return;
        Calendar calendar = buildCalendar(professionalId);
        if (calendar == null) return;

        try {
            calendar.events().delete(CALENDAR_ID, googleEventId).execute();
        } catch (IOException e) {
            log.warn("Falha ao cancelar evento {} no Google Calendar: {}", googleEventId, LogMask.scrub(e.getMessage()));
        }
    }

    private Calendar buildCalendar(java.util.UUID professionalId) {
        IntegrationToken token = calendarService.requireToken(professionalId);
        if (token == null) return null;

        Credential credential = new Credential.Builder(BearerToken.authorizationHeaderAccessMethod())
                .setTransport(new NetHttpTransport())
                .setJsonFactory(GsonFactory.getDefaultInstance())
                .setTokenServerUrl(new com.google.api.client.http.GenericUrl("https://oauth2.googleapis.com/token"))
                .setClientAuthentication(new ClientParametersAuthentication(
                        calendarService.getClientId(),
                        calendarService.getClientSecret()))
                .addRefreshListener(new CredentialRefreshListener() {
                    @Override
                    public void onTokenResponse(Credential credential, TokenResponse tokenResponse) {
                        Instant expiresAt = credential.getExpirationTimeMilliseconds() != null
                                ? Instant.ofEpochMilli(credential.getExpirationTimeMilliseconds())
                                : null;
                        calendarService.updateRefreshedToken(
                                professionalId,
                                credential.getAccessToken(),
                                credential.getRefreshToken(),
                                expiresAt);
                    }

                    @Override
                    public void onTokenErrorResponse(Credential credential, TokenErrorResponse tokenErrorResponse) {
                        log.warn("Falha ao renovar token do Google Calendar para profissional {}: {}",
                                professionalId, tokenErrorResponse.getError());
                    }
                })
                .build();
        credential.setAccessToken(token.getAccessToken());
        credential.setRefreshToken(token.getRefreshToken());
        if (token.getExpiresAt() != null) {
            credential.setExpirationTimeMilliseconds(token.getExpiresAt().toEpochMilli());
        }

        return new Calendar.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credential)
                .setApplicationName(APP_NAME)
                .build();
    }

    private EventDateTime toEventDateTime(Instant instant, ZoneId zone) {
        ZonedDateTime zdt = instant.atZone(zone);
        return new EventDateTime()
                .setDateTime(new DateTime(zdt.toInstant().toEpochMilli()))
                .setTimeZone(zone.getId());
    }
}
