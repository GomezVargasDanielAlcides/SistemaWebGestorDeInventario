package com.emsstore.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PasswordResetService {
    public static final String GENERIC_RESPONSE = "Si el correo pertenece a una cuenta activa, recibirás un enlace para restablecer la contraseña.";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final EmailOutboxService outbox;
    private final EmailCrypto emailCrypto;

    public PasswordResetService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            EmailOutboxService outbox, EmailCrypto emailCrypto) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.emailCrypto = emailCrypto;
    }

    @Transactional
    public void solicitar(String email, String ip) {
        String normalized = email.trim().toLowerCase();
        enforceLimit("ip", ip, 20);
        enforceLimit("email", normalized, 5);
        List<Usuario> usuarios = jdbc.query("SELECT id, nombre, correo FROM usuarios WHERE LOWER(correo)=LOWER(?) AND estado='activo' LIMIT 1 FOR UPDATE",
                (rs, row) -> new Usuario(rs.getInt("id"), rs.getString("nombre"), rs.getString("correo")), normalized);
        if (usuarios.isEmpty()) return;

        Usuario usuario = usuarios.get(0);
        byte[] tokenBytes = new byte[32];
        RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        String hash = sha256(token);
        jdbc.update("DELETE FROM password_reset_tokens WHERE usuario_id=?", usuario.id());
        jdbc.update("INSERT INTO password_reset_tokens(usuario_id,token_hash,expira_en,usado) "
                        + "VALUES(?,?,DATE_ADD(NOW(), INTERVAL 20 MINUTE),FALSE)", usuario.id(), hash);
        String html = outbox.passwordResetHtml(usuario.nombre(), token);
        outbox.enqueue(usuario.correo(), "Recuperación de contraseña | EMS Store", emailCrypto.encrypt(html));
    }

    @Transactional
    public void restablecer(String token, String newPassword) {
        if (!newPassword.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9]).{8,72}$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La clave debe incluir 8-72 caracteres, mayúscula, minúscula, número y símbolo.");
        }
        List<Integer> userIds = jdbc.query("SELECT usuario_id FROM password_reset_tokens WHERE token_hash=? AND expira_en > NOW() AND usado=FALSE LIMIT 1",
                (rs, row) -> rs.getInt(1), sha256(token));
        if (userIds.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "El enlace venció o ya fue utilizado. Solicita uno nuevo.");

        int userId = userIds.get(0);
        int claimed = jdbc.update("UPDATE password_reset_tokens SET usado=TRUE WHERE token_hash=? AND usuario_id=? AND expira_en > NOW() AND usado=FALSE",
                sha256(token), userId);
        if (claimed != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "El enlace venció o ya fue utilizado. Solicita uno nuevo.");
        int updated = jdbc.update("UPDATE usuarios SET contrasena_hash=?, debe_cambiar_contrasena=FALSE WHERE id=? AND estado='activo'",
                passwordEncoder.encode(newPassword), userId);
        if (updated != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "El enlace venció o ya fue utilizado. Solicita uno nuevo.");
        jdbc.update("UPDATE password_reset_tokens SET usado=TRUE WHERE usuario_id=?", userId);
    }

    private void enforceLimit(String scope, String value, int maximum) {
        String key = sha256(value);
        jdbc.update("INSERT INTO password_reset_rate_limits(scope,subject_hash,window_started,attempts) VALUES(?,?,NOW(),1) "
                + "ON DUPLICATE KEY UPDATE attempts=IF(window_started < NOW() - INTERVAL 1 HOUR,1,attempts+1), "
                + "window_started=IF(window_started < NOW() - INTERVAL 1 HOUR,NOW(),window_started)", scope, key);
        Integer attempts = jdbc.queryForObject("SELECT attempts FROM password_reset_rate_limits WHERE scope=? AND subject_hash=?",
                Integer.class, scope, key);
        if (attempts != null && attempts > maximum) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Se alcanzó el límite de solicitudes. Inténtalo más tarde.");
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormatHolder.hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo procesar la operación de recuperación", e);
        }
    }

    private record Usuario(int id, String nombre, String correo) {}
    private static final class HexFormatHolder {
        static String hex(byte[] bytes) {
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) result.append(String.format("%02x", value));
            return result.toString();
        }
    }
}
