package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserFieldValue;
import com.nexxserve.nexxauth.repository.OrganisationUserFieldValueRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The users list is paged, filtered and searched in the database; the summary counts the whole organisation. */
@SpringBootTest
@AutoConfigureMockMvc
class OrganisationUserListIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationUserRepository users;
    @Autowired
    private OrganisationUserFieldValueRepository fieldValues;
    @Autowired
    private TransactionTemplate transactions;

    @Test
    void pagesComeOldestFirstWithTheirPosition() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "ul-page");
        for (int i = 1; i <= 5; i++) {
            createUser(tenant, Map.of("firstName", "User", "username", "u" + i));
        }

        list(tenant, Map.of("page", "1", "size", "2"))
                .andExpect(jsonPath("$.content[*].username", contains("u3", "u4")))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$.page.totalElements").value(5))
                .andExpect(jsonPath("$.page.totalPages").value(3));

        // an oversized page is held to the maximum, a negative index to the first page
        list(tenant, Map.of("page", "-3", "size", "5000"))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(100))
                .andExpect(jsonPath("$.content.length()").value(5));
    }

    @Test
    void searchCoversNamesAddressesAndFieldsAndTakesWildcardsLiterally() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "ul-search");
        createUser(tenant, Map.of("firstName", "Annabel", "lastName", "Stone", "username", "annab"));
        createUser(tenant, Map.of("firstName", "Bob", "username", "bob_x", "email", "builder@crew.io"));
        long carl = createUser(tenant, Map.of("firstName", "Carl", "username", "carl", "phone", "+250788123456"));
        createUser(tenant, Map.of("firstName", "100% Dan", "username", "dan"));
        OrganisationUserFieldValue value = new OrganisationUserFieldValue();
        value.setUserId(carl);
        value.setOrganisationId(tenant.orgId());
        value.setFieldKey("employee_no");
        value.setFieldValue("EMP-7781");
        fieldValues.save(value);

        assertUsernames(tenant, "ANNA", "annab");          // first name, any case
        assertUsernames(tenant, "stone", "annab");         // last name
        assertUsernames(tenant, "crew.io", "bob_x");       // email
        assertUsernames(tenant, "788123", "carl");         // phone
        assertUsernames(tenant, "emp-77", "carl");         // custom field value
        assertUsernames(tenant, "_", "bob_x");             // '_' is a character, not "any one"
        assertUsernames(tenant, "%", "dan");               // '%' is a character, not "anything"
        assertUsernames(tenant, "nobody-here");
    }

    @Test
    void statusFiltersAndTheSummaryCountEveryAccount() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "ul-state");
        long verified = createUser(tenant, Map.of("firstName", "V", "username", "verified", "email", "v@x.io"));
        createUser(tenant, Map.of("firstName", "U", "username", "unverified", "email", "u@x.io",
                "phone", "+250788000111"));
        long off = createUser(tenant, Map.of("firstName", "O", "username", "off", "email", "o@x.io"));
        long gone = createUser(tenant, Map.of("firstName", "G", "username", "gone", "email", "g@x.io"));
        createUser(tenant, Map.of("firstName", "N", "username", "bare"));
        change(verified, user -> user.getEmails().iterator().next().setVerifiedAt(Instant.now()));
        change(off, user -> {
            user.setEnabled(false);
            user.setRequireEmailVerificationAtNextLogin(true);
        });
        change(gone, user -> user.setDeletedAt(Instant.now()));

        assertUsernamesWithStatus(tenant, "active", "verified", "unverified", "bare");
        assertUsernamesWithStatus(tenant, "deactivated", "off");
        assertUsernamesWithStatus(tenant, "deleted", "gone");
        assertUsernamesWithStatus(tenant, "all", "verified", "unverified", "off", "gone", "bare");
        mockMvc.perform(get(tenant.orgPath() + "/users").param("status", "sleeping")
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get(tenant.orgPath() + "/users/summary").header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(3))
                .andExpect(jsonPath("$.deactivated").value(1))
                .andExpect(jsonPath("$.deleted").value(1))
                .andExpect(jsonPath("$.withoutAddress").value(1))
                .andExpect(jsonPath("$.emailUnverified").value(2))           // unverified and off; not deleted
                .andExpect(jsonPath("$.emailUnverifiedNotRequired").value(1)) // off is already asked to verify
                .andExpect(jsonPath("$.phoneUnverified").value(1))
                .andExpect(jsonPath("$.phoneUnverifiedNotRequired").value(1));
    }

    private void assertUsernames(Tenant tenant, String search, String... expected) throws Exception {
        list(tenant, Map.of("search", search))
                .andExpect(jsonPath("$.content[*].username", containsInAnyOrder((Object[]) expected)))
                .andExpect(jsonPath("$.page.totalElements").value(expected.length));
    }

    private void assertUsernamesWithStatus(Tenant tenant, String state, String... expected) throws Exception {
        list(tenant, Map.of("status", state))
                .andExpect(jsonPath("$.content[*].username", containsInAnyOrder((Object[]) expected)));
    }

    private ResultActions list(Tenant tenant, Map<String, String> params) throws Exception {
        var request = get(tenant.orgPath() + "/users").header("Authorization", "Bearer " + tenant.boss());
        params.forEach(request::param);
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private long createUser(Tenant tenant, Map<String, String> fields) throws Exception {
        Map<String, Object> body = new HashMap<>(fields);
        body.put("password", "passw0rd-list");
        String json = mockMvc.perform(post(tenant.orgPath() + "/users")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    private void change(long userId, Consumer<OrganisationUser> edit) {
        transactions.executeWithoutResult(tx -> {
            OrganisationUser user = users.findById(userId).orElseThrow();
            edit.accept(user);
            users.save(user);
        });
    }
}
