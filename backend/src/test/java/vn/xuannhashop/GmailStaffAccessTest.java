package vn.xuannhashop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.xuannhashop.business.identity.application.AccountPasswordService;
import vn.xuannhashop.business.identity.application.GmailCodeSender;
import vn.xuannhashop.business.identity.application.IdentityApplication;
import vn.xuannhashop.business.shared.DomainException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "app.jobs-enabled=false", "app.identity.gmail-only=true", "app.gmail.enabled=true",
    "app.gmail.otp-key=test-only-gmail-access-staff-integration"
})
@AutoConfigureMockMvc
class GmailStaffAccessTest {
    private static final String PASSWORD = "Example!314";
    private static final String OTP_TIME = "vn.xuannhashop.presentation.api.LoginSessions.otpVerifiedAt";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired Mailbox mailbox;
    @Autowired IdentityApplication identity;
    @Autowired AccountPasswordService passwords;

    @Test
    void verifiedSignupCanBecomeAccountantOnlyAfterFreshOwnerOtpAndStartsANewSession() throws Exception {
        String gmail = address();
        UUID owner = createAccount("OWNER", address());
        String ownerGmail = db.queryForObject("select login_gmail from user_account where id=?", String.class, owner);
        MockHttpSession ownerSession = signedIn(ownerGmail, "OWNER");
        MockHttpSession customerSession = new MockHttpSession();
        postAuth(customerSession, "register", Map.of("email", gmail, "password", PASSWORD,
            "name", "Nhân viên kiểm thử", "phone", "0901234567", "address", "Địa chỉ kiểm thử", "role", "OWNER"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("otp"));
        assertThat(db.queryForObject("select count(*) from user_account where login_gmail=?", Integer.class, gmail)).isZero();
        var result = verify(customerSession, gmail).andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("CUSTOMER")).andReturn();
        UUID account = UUID.fromString(json.readTree(result.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(get("/api/accounts").session(customerSession)).andExpect(status().isForbidden());
        grant(customerSession, account, "CUSTOMER", "ACCOUNTANT").andExpect(status().isForbidden());
        mvc.perform(get("/api/accounts").session(ownerSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.gmail == '" + gmail + "')].role").value("CUSTOMER"));
        grant(ownerSession, account, "CUSTOMER", "OWNER").andExpect(status().isBadRequest());
        ownerSession.setAttribute(OTP_TIME, Instant.now().minusSeconds(301));
        grant(ownerSession, account, "CUSTOMER", "ACCOUNTANT").andExpect(status().isForbidden());
        ownerSession.setAttribute(OTP_TIME, Instant.now());
        grant(ownerSession, account, "CUSTOMER", "ACCOUNTANT").andExpect(status().isOk());
        assertThat(db.queryForObject("select customer_id from user_account where id=?", UUID.class, account)).isNotNull();
        assertThat(passwords.recoveryTarget(gmail)).isNull();
        mvc.perform(get("/api/finance/ledger").session(customerSession)).andExpect(status().isUnauthorized());

        allowMailAgain();
        MockHttpSession staff = signedIn(gmail, "ACCOUNTANT");
        mvc.perform(get("/api/finance/ledger").session(staff)).andExpect(status().isOk());
        grant(staff, account, "ACCOUNTANT", "OWNER").andExpect(status().isForbidden());
        grant(ownerSession, account, "ACCOUNTANT", "CUSTOMER").andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(staff)).andExpect(status().isUnauthorized());
    }

    @Test
    void legacyLoginAndEnrollmentAreRejectedAndPrivilegedGoogleUsesOnlyExistingLink() throws Exception {
        UUID old = createAccount("OWNER", null);
        String username = db.queryForObject("select username from user_account where id=?", String.class, old);
        postAuth(new MockHttpSession(), "login", Map.of("username", username, "password", PASSWORD))
            .andExpect(status().isBadRequest());
        postAuth(new MockHttpSession(), "otp/enroll", Map.of("email", address()))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/options")).andExpect(jsonPath("$.gmailOnly").value(true));

        String gmail = address();
        UUID staff = createAccount("TECHNICIAN", gmail);
        var profile = new IdentityApplication.GoogleProfile("subject-" + UUID.randomUUID(), gmail, "Kỹ thuật viên");
        assertThatThrownBy(() -> identity.googleGmailAccount(profile)).isInstanceOf(DomainException.class);
        db.update("insert into google_customer_identity(subject,account_id) values(?,?)", profile.subject(), staff);
        assertThat(identity.googleGmailAccount(profile).id()).isEqualTo(staff);
        assertThat(identity.verifyGoogleGmail(profile, staff, null).role()).isEqualTo("TECHNICIAN");
    }

    private MockHttpSession signedIn(String gmail, String role) throws Exception {
        var session = new MockHttpSession();
        postAuth(session, "login", Map.of("username", gmail, "password", PASSWORD))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("otp"));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        verify(session, gmail).andExpect(status().isOk()).andExpect(jsonPath("$.role").value(role));
        return session;
    }

    private ResultActions verify(MockHttpSession session, String gmail) throws Exception {
        assertThat(mailbox.codes.get(gmail)).isNotBlank();
        return postAuth(session, "otp/verify", Map.of("code", mailbox.codes.get(gmail)));
    }

    private ResultActions postAuth(MockHttpSession session, String path, Map<String, ?> body) throws Exception {
        return mvc.perform(post("/api/auth/" + path).session(session).with(csrf())
            .contentType("application/json").content(json.writeValueAsBytes(body)));
    }

    private ResultActions grant(MockHttpSession session, UUID target, String from, String to) throws Exception {
        return mvc.perform(post("/api/accounts/" + target + "/role").session(session).with(csrf())
            .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
            .content(json.writeValueAsBytes(Map.of("expectedRole", from, "role", to, "reason", "Phân công công việc"))));
    }

    private UUID createAccount(String role, String gmail) {
        UUID id = UUID.randomUUID();
        db.update("insert into user_account(id,username,password_hash,display_name,role,login_gmail) values(?,?,?,?,?,?)",
            id, "staff-" + id, encoder.encode(PASSWORD), "Tài khoản kiểm thử", role, gmail);
        return id;
    }

    private void allowMailAgain() {
        db.update("update gmail_mail_limit set last_sent=now()-interval '61 seconds'");
    }

    private String address() {
        return "authstaff" + UUID.randomUUID().toString().replace("-", "") + "@gmail.com";
    }

    @TestConfiguration
    static class MailConfiguration {
        @Bean Mailbox mailbox() { return new Mailbox(); }
    }

    static class Mailbox implements GmailCodeSender {
        final Map<String,String> codes = new ConcurrentHashMap<>();
        @Override public void send(String recipient, String code) { codes.put(recipient, code); }
    }
}
