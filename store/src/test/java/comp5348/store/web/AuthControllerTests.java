package comp5348.store.web;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTests {

    private static final String LOGIN_JSON = """
            {"username":"customer","password":"COMP5348"}
            """;

    @Autowired MockMvc mockMvc;

    @Test
    void successfulLoginReturnsSafeUserAndCreatesSession() throws Exception {
        MvcResult result = login(LOGIN_JSON).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").isNumber())
                .andExpect(jsonPath("$.user.username").value("customer"))
                .andExpect(jsonPath("$.user.email").value("customer@example.com"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.user.bankAccountNumber").doesNotExist())
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNotNull();
        assertThat(result.getRequest().getSession(false)
                .getAttribute(ApiSecurityInterceptor.SESSION_USER_ID)).isInstanceOf(Long.class);
    }

    @Test
    void invalidCredentialsReturn401() throws Exception {
        login("""
                {"username":"customer","password":"wrong-password"}
                """)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid username or password."));
    }

    @Test
    void sessionPersistsForMe() throws Exception {
        MockHttpSession session = authenticatedSession(LOGIN_JSON);

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("customer"))
                .andExpect(jsonPath("$.user.email").value("customer@example.com"));
    }

    @Test
    void logoutInvalidatesSession() throws Exception {
        MockHttpSession session = authenticatedSession(LOGIN_JSON);

        mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void loginReplacesExistingSession() throws Exception {
        MockHttpSession existingSession = new MockHttpSession();
        existingSession.setAttribute("untrusted", "value");
        String previousSessionId = existingSession.getId();

        MvcResult result = login(LOGIN_JSON, existingSession).andExpect(status().isOk()).andReturn();
        HttpSession authenticatedSession = result.getRequest().getSession(false);

        assertThat(existingSession.isInvalid()).isTrue();
        assertThat(authenticatedSession).isNotNull();
        assertThat(authenticatedSession.getId()).isNotEqualTo(previousSessionId);
        assertThat(authenticatedSession.getAttribute("untrusted")).isNull();
    }

    @Test
    void sessionsKeepUsersIsolated() throws Exception {
        MockHttpSession customer = authenticatedSession(LOGIN_JSON);
        MockHttpSession alice = authenticatedSession("""
                {"username":"alice","password":"alice123"}
                """);

        mockMvc.perform(get("/api/auth/me").session(customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("customer"));
        mockMvc.perform(get("/api/auth/me").session(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("alice"));
    }

    private MockHttpSession authenticatedSession(String body) throws Exception {
        return (MockHttpSession) login(body).andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private org.springframework.test.web.servlet.ResultActions login(String body) throws Exception {
        return login(body, null);
    }

    private org.springframework.test.web.servlet.ResultActions login(String body, MockHttpSession session)
            throws Exception {
        var request = post("/api/auth/login")
                .contentType("application/json")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Origin", "http://localhost:5173")
                .content(body);
        if (session != null) {
            request.session(session);
        }
        return mockMvc.perform(request);
    }
}
