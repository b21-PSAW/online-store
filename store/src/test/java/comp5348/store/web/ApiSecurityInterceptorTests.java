package comp5348.store.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiSecurityInterceptorTests {

    private static final String LOGIN_JSON = """
            {"username":"customer","password":"COMP5348"}
            """;

    @Autowired MockMvc mockMvc;

    @Test
    void missingOrInvalidSessionReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("Authentication required."));

        MockHttpSession invalidSession = new MockHttpSession();
        invalidSession.setAttribute(ApiSecurityInterceptor.SESSION_USER_ID, Long.MAX_VALUE);
        mockMvc.perform(get("/api/auth/me").session(invalidSession))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void missingRequestedWithHeaderReturns403() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header("Origin", "http://localhost:5173")
                        .content(LOGIN_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void trustedAndMissingOriginAreAccepted() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "http://localhost:5173")
                        .content(LOGIN_JSON))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .content(LOGIN_JSON))
                .andExpect(status().isOk());
    }

    @Test
    void untrustedAndLiteralNullOriginsReturn403() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "http://localhost:9999")
                        .content(LOGIN_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Origin", "null")
                        .content(LOGIN_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
