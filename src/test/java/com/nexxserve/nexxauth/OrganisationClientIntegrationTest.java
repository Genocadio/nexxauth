package com.nexxserve.nexxauth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Organisation clients: CRUD (with the once-only static token), per-type auth
 * rules enforced by the client token filter, and per-client CORS. Clients are
 * identified by an opaque {@code clientKey} (sent as {@code X-Client-Id}),
 * never the numeric id.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrganisationClientIntegrationTest {

    private static final String ORG_SLUG = "clients-co";
    private static final String CLIENT_KEY_PATTERN = "cli_[A-Za-z0-9_-]{40,}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void clientLifecycle() throws Exception {
        String boss = register("client-boss@nexx.io", "Client Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);

        // web client: never authenticated, no token
        MvcResult web = mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Web App", "type", "WEB"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Web App"))
                .andExpect(jsonPath("$.type").value("WEB"))
                .andExpect(jsonPath("$.clientKey").value(matchesPattern(CLIENT_KEY_PATTERN)))
                .andExpect(jsonPath("$.requireAuthentication").value(false))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.token").value(nullValue()))
                .andReturn();
        String webKey = clientKey(web);

        // server client: always authenticated, token shown exactly once
        MvcResult server = mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Backend", "type", "SERVER",
                                "settings", Map.of("baseUrl", "https://svc.example.com")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requireAuthentication").value(true))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        JsonNode serverJson = objectMapper.readTree(server.getResponse().getContentAsString());
        String serverKey = serverJson.get("clientKey").asString();
        String serverToken = serverJson.get("token").asString();

        // list: both present, no token leaks
        mockMvc.perform(get(clients).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].token").value(nullValue()));

        mockMvc.perform(get(clients + "/" + webKey).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Web App"));

        // update: name, disable
        mockMvc.perform(patch(clients + "/" + webKey)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Web App v2", "enabled", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Web App v2"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.token").value(nullValue()));

        // rotate: fresh token, shown once again
        MvcResult rotated = mockMvc.perform(post(clients + "/" + serverKey + "/rotate-token")
                        .header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.token").value(not(serverToken)))
                .andReturn();
        String rotatedToken = objectMapper.readTree(rotated.getResponse().getContentAsString()).get("token").asString();

        // rotating changes the accepted token
        String users = usersPath(platform, orgId);
        mockMvc.perform(get(users)
                        .header("X-Client-Id", serverKey)
                        .header("Authorization", bearer(serverToken)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(users)
                        .header("X-Client-Id", serverKey)
                        .header("Authorization", bearer(rotatedToken)))
                .andExpect(status().isOk());

        // delete
        mockMvc.perform(delete(clients + "/" + webKey).header("Authorization", bearer(boss)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(clients + "/" + webKey).header("Authorization", bearer(boss)))
                .andExpect(status().isNotFound());
    }

    @Test
    void typeRulesAreEnforced() throws Exception {
        String boss = register("client-type@nexx.io", "Client Type Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);

        // forced rules cannot be contradicted
        mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Bad Web", "type", "WEB", "requireAuthentication", true))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Bad Server", "type", "SERVER", "requireAuthentication", false))))
                .andExpect(status().isBadRequest());

        // apps default to no auth; can be enabled later
        MvcResult app = mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "iOS App", "type", "IOS"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requireAuthentication").value(false))
                .andExpect(jsonPath("$.token").value(nullValue()))
                .andReturn();
        String appKey = clientKey(app);

        // toggling auth on for an app issues a token once
        mockMvc.perform(patch(clients + "/" + appKey)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("requireAuthentication", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requireAuthentication").value(true))
                .andExpect(jsonPath("$.token").isNotEmpty());

        // toggling it back off clears the token
        mockMvc.perform(patch(clients + "/" + appKey)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("requireAuthentication", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requireAuthentication").value(false))
                .andExpect(jsonPath("$.token").value(nullValue()));

        // the type is immutable: an unrelated update leaves it unchanged
        mockMvc.perform(get(clients + "/" + appKey).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("IOS"))
                .andExpect(jsonPath("$.requireAuthentication").value(false));

        // rotating a token for a non-auth client is rejected
        mockMvc.perform(post(clients + "/" + appKey + "/rotate-token")
                        .header("Authorization", bearer(boss)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void accessRulesFollowClientTypeAndToken() throws Exception {
        String boss = register("client-access@nexx.io", "Client Access Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);
        String users = usersPath(platform, orgId);
        String orgLogin = "/" + platform + "/auth/login";
        String orgRegister = "/" + platform + "/auth/register";
        String orgRefresh = "/" + platform + "/auth/refresh";

        String webKey = createClient(boss, clients, "Web", "WEB", null);
        String disabledKey = createClient(boss, clients, "Disabled", "WEB", Map.of("enabled", false));
        Client server = createTokenClient(boss, clients, "Server", "SERVER");
        String noAuthAppKey = createClient(boss, clients, "App", "ANDROID", null);
        Client authApp = createTokenClient(boss, clients, "App Auth", "IOS");

        // non-auth clients may only hit the org auth endpoints (login,
        // register, refresh, logout) — the org API is blocked
        mockMvc.perform(post(orgLogin)
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(orgRegister)
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get(users).header("X-Client-Id", webKey))
                .andExpect(status().isForbidden());
        // refresh/logout pass the client filter and are validated by the
        // controller (empty body -> 400, not 403)
        mockMvc.perform(post(orgRefresh)
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(orgRefresh.replace("/refresh", "/logout"))
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(users).header("X-Client-Id", noAuthAppKey))
                .andExpect(status().isForbidden());

        // unknown / disabled clients are rejected up front
        mockMvc.perform(get(users).header("X-Client-Id", "cli_unknown"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(users).header("X-Client-Id", "cli_another-missing"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(users).header("X-Client-Id", disabledKey))
                .andExpect(status().isForbidden());

        // auth clients need their token
        mockMvc.perform(get(users).header("X-Client-Id", server.clientKey))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(users)
                        .header("X-Client-Id", server.clientKey)
                        .header("Authorization", bearer("nx_wrong")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(users)
                        .header("X-Client-Id", server.clientKey)
                        .header("Authorization", bearer(server.token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0));

        // an app's token ships in the app and is public: it grants no services,
        // so it cannot manage users the way the backend can
        mockMvc.perform(get(users)
                        .header("X-Client-Id", authApp.clientKey)
                        .header("Authorization", bearer(authApp.token)))
                .andExpect(status().isForbidden());

        // an authenticated client can still hit org auth endpoints
        mockMvc.perform(post(orgLogin)
                        .header("X-Client-Id", server.clientKey)
                        .header("Authorization", bearer(server.token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        // clients are scoped to their own organisation
        long otherOrgId = createOrg(boss, "other-co");
        mockMvc.perform(get("/" + platform + "/organisations/" + otherOrgId + "/users")
                        .header("X-Client-Id", server.clientKey)
                        .header("Authorization", bearer(server.token)))
                .andExpect(status().isForbidden());
    }

    @Test
    void webClientLetsAuthenticatedOrgUserThrough() throws Exception {
        String boss = register("client-webuser@nexx.io", "Client Web User Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);
        String users = usersPath(platform, orgId);
        String orgAuth = "/" + platform + "/auth";

        String webKey = createClient(boss, clients, "Web", "WEB", null);
        String orgPath = "/" + platform + "/organisations/" + orgId;

        // an org user holding READ permission
        long roleId = objectMapper.readTree(mockMvc.perform(post(orgPath + "/roles")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "reader", "permissions",
                                List.of("ORGANISATION_USER_READ")))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        long readerId = objectMapper.readTree(mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "alice",
                                "password", "password1", "firstName", "A", "lastName", "L"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("user").get("id").asLong();
        mockMvc.perform(patch(orgPath + "/users/" + readerId)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("roleIds", List.of(roleId)))))
                .andExpect(status().isOk());
        String aliceToken = objectMapper.readTree(mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", webKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "alice", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();

        // the web client alone is still blocked from the org API
        mockMvc.perform(get(users).header("X-Client-Id", webKey))
                .andExpect(status().isForbidden());

        // but with a valid org-user JWT, the user proceeds under their own roles
        mockMvc.perform(get(users)
                        .header("X-Client-Id", webKey)
                        .header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk());

        // a disabled/unknown org-user token is still blocked (no org auth set)
        mockMvc.perform(get(users)
                        .header("X-Client-Id", webKey)
                        .header("Authorization", bearer("nx_not-a-real-token")))
                .andExpect(status().isForbidden());
    }

    @Test
    void orgUserFromForeignOriginWithoutClientIsBlocked() throws Exception {
        String boss = register("client-foreign@nexx.io", "Client Foreign Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);
        String users = usersPath(platform, orgId);
        String orgAuth = "/" + platform + "/auth";

        String orgPath = "/" + platform + "/organisations/" + orgId;

        // register a user via a temporary client, then test access without client
        String tempKey = createClient(boss, clients, "Temp", "WEB", null);
        long roleId = objectMapper.readTree(mockMvc.perform(post(orgPath + "/roles")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "reader", "permissions",
                                List.of("ORGANISATION_USER_READ")))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        long userId = objectMapper.readTree(mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", tempKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "username", "bob",
                                "password", "password1", "firstName", "B", "lastName", "L"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("user").get("id").asLong();
        mockMvc.perform(patch(orgPath + "/users/" + userId)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("roleIds", List.of(roleId)))))
                .andExpect(status().isOk());
        String bobToken = objectMapper.readTree(mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", tempKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("organisationId", orgId, "identifier", "bob", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("accessToken").asString();

        // org user + no client id + foreign origin -> blocked (default-deny)
        mockMvc.perform(get(users)
                        .header("Authorization", bearer(bobToken))
                        .header("Origin", "https://evil.example.com"))
                .andExpect(status().isForbidden());

        // org user + no client id + same-origin (server's own host) -> allowed
        mockMvc.perform(get(users)
                        .header("Authorization", bearer(bobToken))
                        .header("Origin", "http://localhost"))
                .andExpect(status().isOk());

        // org user + no client id + no origin (server-to-server / self) -> allowed
        mockMvc.perform(get(users).header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk());

        // a platform user with no client id and a foreign origin is still allowed
        // (self/local admin path is limited to platform users, not blocked by origin)
        mockMvc.perform(get(users)
                        .header("Authorization", bearer(boss))
                        .header("Origin", "https://evil.example.com"))
                .andExpect(status().isOk());

        // ...and a foreign-origin org user IS allowed once a client id is present
        createClient(boss, clients, "Web", "WEB", null);
        // (per-client CORS gating is covered by corsAppliesPerClient)
    }

    @Test
    void corsAppliesPerClient() throws Exception {
        String boss = register("client-cors@nexx.io", "Client Cors Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);

        String webKey = createClient(boss, clients, "Web", "WEB", null);
        String serverKey = createClient(boss, clients, "Server", "SERVER", null);

        // Create links with CORS enabled for each client
        String webLinks = clients + "/" + webKey + "/links";
        mockMvc.perform(post(webLinks)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("origin", "https://app.example.com", "allowCors", true))))
                .andExpect(status().isCreated());
        // a server client never runs in a browser: an origin on it would invite
        // putting its secret token in a web page
        String serverLinks = clients + "/" + serverKey + "/links";
        mockMvc.perform(post(serverLinks)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("origin", "https://svc.example.com", "allowCors", true))))
                .andExpect(status().isBadRequest());

        // matching preflight -> 200 with CORS headers, no auth involved
        mockMvc.perform(options("/" + platform + "/auth/login")
                        .header("X-Client-Id", webKey)
                        .header("Origin", "https://app.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.com"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("X-Client-Id")));

        // non-matching origin -> no CORS headers
        mockMvc.perform(options("/" + platform + "/auth/login")
                        .header("X-Client-Id", webKey)
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        // actual request echoes the allowed origin
        mockMvc.perform(post("/" + platform + "/auth/login")
                        .header("X-Client-Id", webKey)
                        .header("Origin", "https://app.example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.com"));

        // so a browser page calling with the server client's id gets no CORS headers
        mockMvc.perform(options("/" + platform + "/organisations/" + orgId + "/users")
                        .header("X-Client-Id", serverKey)
                        .header("Origin", "https://svc.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void corsPreflightWithoutClientIdHeader() throws Exception {
        // Real browsers strip custom headers from preflights, so the OPTIONS
        // request cannot carry X-Client-Id. It must still be answered for an
        // origin some client trusts — otherwise the browser blocks the real
        // request even though its client allows the origin.
        String boss = register("client-preflight@nexx.io", "Client Preflight Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);
        String webKey = createClient(boss, clients, "Web", "WEB", null);

        // Create a link with CORS enabled
        mockMvc.perform(post(clients + "/" + webKey + "/links")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("origin", "https://app.example.com", "allowCors", true))))
                .andExpect(status().isCreated());

        // trusted-origin preflight without X-Client-Id -> answered
        mockMvc.perform(options("/" + platform + "/auth/login")
                        .header("Origin", "https://app.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.com"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("X-Client-Id")));

        // origin no client trusts -> no CORS headers
        mockMvc.perform(options("/" + platform + "/auth/login")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        // the real request still requires its own X-Client-Id: no per-client
        // headers are echoed for cross-origin requests without one
        mockMvc.perform(post("/" + platform + "/auth/login")
                        .header("Origin", "https://app.example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void roleRestrictionAllowlistAndBlocklist() throws Exception {
        String boss = register("client-roles@nexx.io", "Client Roles Platform");
        long orgId = createOrg(boss, ORG_SLUG);
        String platform = getPlatformSlug(boss);
        String clients = clientsPath(platform, orgId);
        String org = "/" + platform + "/organisations/" + orgId;
        String orgAuth = "/" + platform + "/auth";

long adminRole = createRole(boss, org, "admin", true, "ORGANISATION_USER_READ");
        long viewerRole = createRole(boss, org, "viewer", "ORGANISATION_USER_READ");

        String allowKey = createClientWithRoles(boss, clients, "AllowClient", "WEB",
                Set.of("admin"), "ALLOWLIST");
        String blockKey = createClientWithRoles(boss, clients, "BlockClient", "WEB",
                Set.of("admin"), "BLOCKLIST");
        String openKey = createClient(boss, clients, "OpenClient", "WEB", null);

        long aliceId = registerOrgUser(orgAuth, allowKey, "alice", "password1");
        long bobId = registerOrgUser(orgAuth, allowKey, "bob", "password1");
        patchOrgUser(boss, org, aliceId, Map.of("roleIds", List.of(adminRole)));
        patchOrgUser(boss, org, bobId, Map.of("roleIds", List.of(viewerRole)));

        // ALLOWLIST: alice (admin) allowed, bob (viewer) blocked
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", allowKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "alice", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk());
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", allowKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "bob", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Your role is not permitted to authenticate from this client"));

        // BLOCKLIST: alice (admin) blocked, bob (viewer) allowed
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", blockKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "alice", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Your role is not permitted to authenticate from this client"));
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", blockKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "bob", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk());

        // NO RESTRICTION: both can login
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", openKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "alice", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk());
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", openKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "bob", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk());

        // response carries the roleRestrictionMode
        mockMvc.perform(get(clients + "/" + allowKey).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleRestrictionMode").value("ALLOWLIST"))
                .andExpect(jsonPath("$.allowedRoles[0]").value("admin"));
        mockMvc.perform(get(clients + "/" + blockKey).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleRestrictionMode").value("BLOCKLIST"));
        mockMvc.perform(get(clients + "/" + openKey).header("Authorization", bearer(boss)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleRestrictionMode").value("NONE"));

        // switching from ALLOWLIST to NONE removes restriction
        mockMvc.perform(patch(clients + "/" + allowKey)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("roleRestrictionMode", "NONE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleRestrictionMode").value("NONE"));
        mockMvc.perform(post(orgAuth + "/login")
                        .header("X-Client-Id", allowKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("identifier", "bob", "identifierType", "USERNAME", "password", "password1"))))
                .andExpect(status().isOk());
    }

    // --- helpers ---

    private String register(String email, String platformName) throws Exception {
        MvcResult result = PlatformSignup.register(mockMvc, objectMapper, Map.of(
                                "firstName", "F",
                                "lastName", "L",
                                "email", email,
                                "password", "password1",
                                "platformName", platformName))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    /** Creates the org and returns the org ID. */
    private long createOrg(String boss, String slug) throws Exception {
        String platformSlug = getPlatformSlug(boss);
        MvcResult result = mockMvc.perform(post("/" + platformSlug + "/organisations")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", slug, "slug", slug))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private String getPlatformSlug(String boss) throws Exception {
        return objectMapper.readTree(
                        mockMvc.perform(get("/auth/me")
                                        .header("Authorization", bearer(boss)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse().getContentAsString())
                .get("platforms").get(0).get("slug").asString();
    }

    private String createClient(String boss, String clients, String name, String type,
                                Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("type", type);
        if (extra != null) {
            body.putAll(extra);
        }
        return clientKey(mockMvc.perform(post(clients)
                .header("Authorization", bearer(boss))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private Client createTokenClient(String boss, String clients, String name, String type) throws Exception {
        MvcResult result = mockMvc.perform(post(clients)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "type", type, "requireAuthentication", true))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return new Client(node.get("clientKey").asString(), node.get("token").asString());
    }

    private record Client(String clientKey, String token) {
    }

    private String clientsPath(String platformSlug, long orgId) {
        return "/" + platformSlug + "/organisations/" + orgId + "/clients";
    }

    private String usersPath(String platformSlug, long orgId) {
        return "/" + platformSlug + "/organisations/" + orgId + "/users";
    }

    private String clientKey(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("clientKey").asString();
    }

    private String createClientWithRoles(String boss, String clients, String name, String type,
                                         Set<String> roles, String mode) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("type", type);
        body.put("allowedRoles", List.copyOf(roles));
        body.put("roleRestrictionMode", mode);
        return clientKey(mockMvc.perform(post(clients)
                .header("Authorization", bearer(boss))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private long registerOrgUser(String orgAuth, String clientKey, String identifier, String password) throws Exception {
        MvcResult result = mockMvc.perform(post(orgAuth + "/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", identifier, "password", password,
                                "firstName", "F", "lastName", "L"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("user").get("id").asLong();
    }

    private long createRole(String boss, String org, String name, String... permissions) throws Exception {
        return createRole(boss, org, name, null, permissions);
    }

    private long createRole(String boss, String org, String name, Boolean isDefault,
                            String... permissions) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("permissions", List.of(permissions));
        if (isDefault != null) body.put("isDefault", isDefault);
        MvcResult result = mockMvc.perform(post(org + "/roles")
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private void patchOrgUser(String boss, String org, long userId, Map<String, Object> body) throws Exception {
        mockMvc.perform(patch(org + "/users/" + userId)
                        .header("Authorization", bearer(boss))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk());
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}