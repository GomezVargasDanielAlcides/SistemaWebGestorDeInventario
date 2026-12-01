package com.emsstore.backend.service;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class EmailOutboxService {
    private final JdbcTemplate jdbc;
    private final EmailCrypto crypto;
    private final RestClient resend;
    private final String apiKey;
    private final String from;
    private final String frontendUrl;

    public EmailOutboxService(JdbcTemplate jdbc, EmailCrypto crypto,
            @Value("${app.resend.api-key:}") String apiKey,
            @Value("${app.mail.from:}") String from,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.resend = RestClient.builder().baseUrl("https://api.resend.com").build();
        this.apiKey = apiKey;
        this.from = from;
        this.frontendUrl = frontendUrl.replaceAll("/$", "");
    }

    public String passwordResetHtml(String name, String token) {
        String safeName = name == null ? "" : name.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
        String link = frontendUrl + "/restablecer-contrasena?token=" + token;
        return "<!doctype html><html><body style='margin:0;background:#f4f6f8;font-family:Arial,sans-serif;color:#243042'>"
                + "<table role='presentation' width='100%' cellspacing='0' cellpadding='0'><tr><td align='center' style='padding:32px 12px'>"
                + "<table role='presentation' width='560' style='max-width:560px;background:#fff;border-radius:12px;padding:36px'>"
                + "<tr><td><h1 style='font-size:24px;margin:0 0 20px'>EMS Store</h1><p>Hola " + safeName + ",</p>"
                + "<p>Recibimos una solicitud para restablecer la contraseña de tu cuenta.</p>"
                + "<p style='margin:28px 0'><a href='" + link + "' style='background:#1769aa;color:#fff;padding:13px 22px;border-radius:6px;text-decoration:none'>Restablecer contraseña</a></p>"
                + "<p>Este enlace vence en 20 minutos y solo puede utilizarse una vez.</p>"
                + "<p>Si el botón no funciona, copia este enlace en tu navegador:<br><a href='" + link + "'>" + link + "</a></p>"
                + "<p>Si no solicitaste este cambio, puedes ignorar este correo. Tu contraseña no cambiará.</p>"
                + "<hr style='border:0;border-top:1px solid #e5e7eb;margin:28px 0'><small>EMS Store</small></td></tr></table></td></tr></table></body></html>";
    }

    @Transactional
    public void enqueue(String recipient, String subject, byte[] encryptedHtml) {
        jdbc.update("INSERT INTO email_outbox(recipient,subject,html_body,status,attempts,next_attempt_at,created_at,expires_at) "
                + "VALUES(?,?,?,'PENDING',0,NOW(),NOW(),DATE_ADD(NOW(), INTERVAL 20 MINUTE))", recipient, subject, encryptedHtml);
    }

    @Scheduled(fixedDelayString = "${app.email.outbox-poll-ms:5000}")
    public void procesarPendientes() {
        String owner = UUID.randomUUID().toString();
        List<Email> claimed = reclamar(owner);
        for (Email email : claimed) enviar(email, owner);
    }

    private List<Email> reclamar(String owner) {
        jdbc.update("UPDATE email_outbox SET status='PROCESSING',claimed_by=?,locked_until=DATE_ADD(NOW(), INTERVAL 2 MINUTE) "
                + "WHERE ((status='PENDING' AND next_attempt_at<=NOW()) OR (status='PROCESSING' AND locked_until<NOW())) "
                + "ORDER BY id LIMIT 10", owner);
        return jdbc.query("SELECT id,recipient,subject,html_body,attempts,(expires_at>NOW()) AS not_expired FROM email_outbox WHERE claimed_by=? AND status='PROCESSING'",
                (rs, row) -> new Email(rs.getLong("id"), rs.getString("recipient"), rs.getString("subject"),
                        rs.getBytes("html_body"), rs.getInt("attempts"), rs.getBoolean("not_expired")), owner);
    }

    private void enviar(Email email, String owner) {
        try {
            if (!email.notExpired()) {
                jdbc.update("UPDATE email_outbox SET status='FAILED',claimed_by=NULL,locked_until=NULL WHERE id=? AND claimed_by=?",
                        email.id(), owner);
                return;
            }
            if (apiKey == null || apiKey.isBlank() || from == null || from.isBlank()) {
                throw new DeliveryFailure("Configuración de Resend incompleta", true);
            }
            resend.post().uri("/emails").contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .header("Idempotency-Key", "ems-store-reset-" + email.id())
                    .body(java.util.Map.of("from", from, "to", List.of(email.recipient()),
                            "subject", email.subject(), "html", crypto.decrypt(email.htmlBody())))
                    .exchange((request, response) -> {
                        if (response.getStatusCode().isError()) {
                            boolean permanent = response.getStatusCode().is4xxClientError()
                                    && response.getStatusCode().value() != 408
                                    && response.getStatusCode().value() != 429;
                            throw new DeliveryFailure("Resend respondió con error HTTP " + response.getStatusCode().value(), permanent);
                        }
                        return null;
                    });
            jdbc.update("UPDATE email_outbox SET status='SENT',sent_at=NOW(),claimed_by=NULL,locked_until=NULL "
                    + "WHERE id=? AND claimed_by=?", email.id(), owner);
        } catch (DeliveryFailure ex) {
            reprogramar(email, owner, ex.permanent());
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            reprogramar(email, owner, status >= 400 && status < 500 && status != 408 && status != 429);
        } catch (RuntimeException ex) {
            reprogramar(email, owner, false);
        }
    }

    private void reprogramar(Email email, String owner, boolean permanent) {
        int attempts = email.attempts() + 1;
        boolean failed = permanent || attempts >= 8;
        long delayMinutes = Math.min(360, 1L << Math.min(attempts, 8));
        jdbc.update("UPDATE email_outbox SET attempts=?,status=?,next_attempt_at=DATE_ADD(NOW(), INTERVAL ? MINUTE),claimed_by=NULL,locked_until=NULL "
                        + "WHERE id=? AND claimed_by=?",
                attempts, failed ? "FAILED" : "PENDING", delayMinutes, email.id(), owner);
    }

    private record Email(long id, String recipient, String subject, byte[] htmlBody, int attempts, boolean notExpired) {}
    private static final class DeliveryFailure extends RuntimeException {
        private final boolean permanent;
        DeliveryFailure(String message, boolean permanent) { super(message); this.permanent = permanent; }
        boolean permanent() { return permanent; }
    }
}
