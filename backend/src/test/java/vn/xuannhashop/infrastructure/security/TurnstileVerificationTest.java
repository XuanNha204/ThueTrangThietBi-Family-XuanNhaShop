package vn.xuannhashop.infrastructure.security;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.RestClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import vn.xuannhashop.business.identity.application.GmailCodeSender;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "app.jobs-enabled=false", "app.gmail.enabled=true",
    "app.gmail.otp-key=test-key-for-turnstile-integration-tests-only"
})
@AutoConfigureMockMvc
class TurnstileVerificationTest {
    private static final String SITEVERIFY = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private static final String HOSTNAME = "mywebapp.id.vn";
    private static final String CONFIRMED = """
        {"success":true,"hostname":"mywebapp.id.vn","action":"%s"}
        """;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MockRestServiceServer cloudflare;

    @BeforeEach
    void resetStub() {
        cloudflare.reset();
    }

    @Test
    void publicOptionsExposeOnlySiteKeyAndUnverifiedFormsAreRejected() throws Exception {
        mvc.perform(get("/api/auth/options")).andExpect(status().isOk())
            .andExpect(jsonPath("$.turnstileSiteKey").value("test-site"))
            .andExpect(jsonPath("$.turnstileSecretKey").doesNotExist());
        submit("/login", login("")).andExpect(status().isBadRequest());
        submit("/register", registration(" ")).andExpect(status().isBadRequest());
        submit("/password/recovery/start", Map.of("email", "securitytest@gmail.com"))
            .andExpect(status().isBadRequest());
        cloudflare.verify();
    }

    @Test
    void eachFormProceedsOnlyWithItsOwnAction() throws Exception {
        expect("login", CONFIRMED.formatted("login"));
        expect("register", CONFIRMED.formatted("register"));
        expect("recovery", CONFIRMED.formatted("password_recovery"));

        submit("/login", login("login")).andExpect(status().isUnauthorized());
        submit("/register", registration("register")).andExpect(status().isOk())
            .andExpect(jsonPath("$.stage").value("otp"));
        submit("/password/recovery/start", Map.of("email", "securitytest@gmail.com", "turnstileToken", "recovery"))
            .andExpect(status().isAccepted());
        cloudflare.verify();
    }

    @Test
    void rejectedMismatchedAndUnavailableVerificationsDoNotReachLogin() throws Exception {
        expect("invalid", """
            {"success":false,"error-codes":["timeout-or-duplicate"]}
            """);
        expect("wrong-action", CONFIRMED.formatted("register"));
        expect("wrong-site", CONFIRMED.formatted("login").replace(HOSTNAME, "other.example"));
        cloudflare.expect(requestTo(SITEVERIFY)).andRespond(withServerError());

        submit("/login", login("invalid")).andExpect(status().isBadRequest());
        submit("/login", login("wrong-action")).andExpect(status().isBadRequest());
        submit("/login", login("wrong-site")).andExpect(status().isBadRequest());
        submit("/login", login("service-error")).andExpect(status().isServiceUnavailable());
        cloudflare.verify();
    }

    private void expect(String token, String result) {
        cloudflare.expect(requestTo(SITEVERIFY)).andExpect(method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.jsonPath("$.secret").value("test-secret"))
            .andExpect(MockRestRequestMatchers.jsonPath("$.response").value(token)).andRespond(withSuccess(result, MediaType.APPLICATION_JSON));
    }

    private ResultActions submit(String path, Map<String, String> body) throws Exception {
        return mvc.perform(post("/api/auth" + path).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(body)));
    }

    private static Map<String, String> login(String token) {
        return Map.of("username", "turnstile-no-account", "password", "Example!707", "turnstileToken", token);
    }

    private static Map<String, String> registration(String token) {
        return Map.of("email", "turnstileintegration" + java.util.UUID.randomUUID().toString().replace("-", "") + "@gmail.com",
            "password", "Example!707", "name", "Test", "phone", "0900000000", "address", "Test",
            "turnstileToken", token);
    }

    @TestConfiguration
    static class MailAndCloudflare {
        @Bean
        RestClient.Builder verificationRequests() {
            return RestClient.builder();
        }

        @Bean
        MockRestServiceServer cloudflare(RestClient.Builder verificationRequests) {
            return MockRestServiceServer.bindTo(verificationRequests).build();
        }

        @Bean
        @Primary
        TurnstileVerification enabledVerification(RestClient.Builder verificationRequests, MockRestServiceServer stub) {
            return new TurnstileVerification(true, "test-site", "test-secret", HOSTNAME, verificationRequests.build());
        }

        @Bean
        GmailCodeSender mail() {
            return (recipient, code) -> {};
        }
    }
}
