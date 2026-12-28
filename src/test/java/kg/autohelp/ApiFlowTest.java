package kg.autohelp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "app.jwt-secret=test-secret-test-secret-test-secret",
        "app.dev-tokens=true",
        "app.revenue-percent=10",
        "app.our-percent=70"
})
@AutoConfigureMockMvc
class ApiFlowTest {
    @Autowired MockMvc mvc;

    private String token(String user, String role) throws Exception {
        String body = mvc.perform(post("/dev/token").param("user", user).param("role", role))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.token");
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder r, String json) {
        return r.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void orderFromCreationToMoney() throws Exception {
        String client = token("client-1", "customer");
        String stranger = token("client-2", "customer");
        String driver = token("driver-1", "provider");
        String admin = token("boss", "admin");

        String created = mvc.perform(as(client, post("/api/orders"), """
                {"service":"tow","description":"car will not start",
                 "pickup":{"id":"p1","name":"Ala-Too","address":"Chui","lat":42.87,"lng":74.6}}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String order = "/api/orders/" + JsonPath.<String>read(created, "$.id");

        mvc.perform(as(driver, put("/api/providers/me"), """
                {"name":"Azamat","phone":"+996700000000"}""")).andExpect(status().isOk());

        // Pending provider cannot offer yet
        mvc.perform(as(driver, put(order + "/offer"), """
                {"eta":15,"distance":2.5}""")).andExpect(status().isForbidden());

        // Admin approves provider
        mvc.perform(as(admin, put("/api/admin/providers/driver-1/verification"), """
                {"status":"approved"}""")).andExpect(status().isOk());

        mvc.perform(as(driver, put(order + "/offer"), """
                {"eta":15,"distance":2.5}""")).andExpect(status().isOk());
        mvc.perform(as(stranger, get(order), "")).andExpect(status().isNotFound());

        mvc.perform(as(client, post(order + "/accept"), """
                {"providerId":"driver-1","price":1000}""")).andExpect(status().isConflict());
        mvc.perform(as(client, post(order + "/accept"), """
                {"providerId":"driver-1","price":1500}""")).andExpect(status().isOk());

        mvc.perform(as(client, post(order + "/status"), "{\"status\":\"enroute\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(driver, post(order + "/status"), "{\"status\":\"completed\"}"))
                .andExpect(status().isConflict());
        for (String s : new String[] {"enroute", "inprogress", "completed", "completed"}) {
            mvc.perform(as(driver, post(order + "/status"), "{\"status\":\"" + s + "\"}"))
                    .andExpect(status().isOk());
        }

        String period = "/api/admin/settlements?from=2000-01-01T00:00:00Z&to=2100-01-01T00:00:00Z";
        mvc.perform(as(client, get(period), "")).andExpect(status().isForbidden());
        mvc.perform(as(admin, get(period), ""))
                .andExpect(jsonPath("$.orders").value(1))
                .andExpect(jsonPath("$.ours").value(105.0))
                .andExpect(jsonPath("$.partner").value(45.0));
    }

    @Test
    void noTokenNoAccess() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }
}
