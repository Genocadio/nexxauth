package com.nexxserve.nexxauth.security.jwt;

import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.entity.OrganisationSigningKey;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/**
 * Issues and verifies organisation access tokens. Each organisation signs its
 * own tokens with its private key (RS256) so other services can verify them
 * with the organisation's public key; the key id travels in the JWT header.
 * Claims carry only the user's roles - permissions are an internal nexxauth
 * concern and are resolved from the database on every request, never exposed
 * in the token.
 */
@Service
public class OrgJwtService {

    public static final String CLAIM_TYPE = "type";
    public static final String TYPE_ORG_ACCESS = "org-access";
    public static final String TYPE_ACTION_TOKEN = "action-token";
    public static final String CLAIM_ORG_ID = "orgId";
    public static final String CLAIM_ORG_SLUG = "orgSlug";
    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_DATA_HASH = "dataHash";
    public static final String CLAIM_EMAIL_VERIFIED = "emailVerified";
    public static final String CLAIM_PHONE_VERIFIED = "phoneVerified";
    public static final String CLAIM_ACTIONS = "actions";
    public static final String CLAIM_IDENTIFIER = "identifier";
    public static final String CLAIM_IDENTIFIER_TYPE = "identifierType";
    public static final String CLAIM_PURPOSE = "purpose";
    /** In a verification token: the nonce its code is bound to (only its hash is stored). */
    public static final String CLAIM_BINDING = "bind";
    public static final Duration ACTION_TOKEN_TTL = Duration.ofMinutes(5);

    /**
     * Which step issued an action token, and therefore what it may be used for.
     * <ul>
     *   <li>{@link #STAGE_GATED}: the user fully signed in but must finish a
     *       pending action (change a temporary password, verify an address).
     *       The only stage that authenticates the self-service
     *       {@code /users/me} endpoints, and it may trade a verification code
     *       for a session.</li>
     *   <li>{@link #STAGE_CHALLENGE}: the password was right but a second step
     *       (2FA / verify at next login) is pending. It names the user only so
     *       {@code /login} can complete that challenge; it authenticates
     *       nothing on its own.</li>
     *   <li>{@link #STAGE_VERIFICATION}: handed to anyone who asks for a code.
     *       Carries the identifier only (never a user id) and is only a hint for
     *       the follow-up request.</li>
     * </ul>
     */
    public static final String CLAIM_STAGE = "stage";
    public static final String STAGE_GATED = "gated";
    public static final String STAGE_CHALLENGE = "challenge";
    public static final String STAGE_VERIFICATION = "verification";

    /** Audience prefix of organisation access tokens: {@code org:<orgId>}. */
    public static final String AUDIENCE_PREFIX = "org:";

    private final JwtProperties properties;
    private final OrgKeyService orgKeyService;
    private final ObjectMapper objectMapper;
    private final TokenKeys tokenKeys;

    public OrgJwtService(JwtProperties properties, OrgKeyService orgKeyService,
                         ObjectMapper objectMapper, TokenKeys tokenKeys) {
        this.properties = properties;
        this.orgKeyService = orgKeyService;
        this.objectMapper = objectMapper;
        this.tokenKeys = tokenKeys;
    }

    /** The audience an organisation's access tokens are issued for. */
    public static String audienceOf(Long organisationId) {
        return AUDIENCE_PREFIX + organisationId;
    }

    /** Token for a fully signed-in user who still has a gating action. */
    public String generateGatedToken(Organisation organisation, String identifier,
                                     Long userId, List<OrgUserAction> actions) {
        return generateActionToken(organisation, identifier, null, userId, actions, null, ACTION_TOKEN_TTL,
                STAGE_GATED);
    }

    /** Token for a password-verified user with a pending login challenge. */
    public String generateChallengeToken(Organisation organisation, String identifier,
                                         Long userId, List<OrgUserAction> actions) {
        return generateActionToken(organisation, identifier, null, userId, actions, null, ACTION_TOKEN_TTL,
                STAGE_CHALLENGE);
    }

    /** Hint token returned when a code is requested: identifier only, never a user. */
    public String generateVerificationToken(Organisation organisation,
                                            String identifier,
                                            OrgIdentifierType identifierType,
                                            List<OrgUserAction> actions,
                                            String purpose, Duration ttl) {
        return generateVerificationToken(organisation, identifier, identifierType, actions, purpose, ttl, null);
    }

    /** A verification token carrying {@code binding}: the code sent with it is
     * only accepted together with this token. */
    public String generateVerificationToken(Organisation organisation,
                                            String identifier,
                                            OrgIdentifierType identifierType,
                                            List<OrgUserAction> actions,
                                            String purpose, Duration ttl, String binding) {
        return generateActionToken(organisation, identifier, identifierType, null, actions, purpose, ttl,
                STAGE_VERIFICATION, binding);
    }

    private String generateActionToken(Organisation organisation,
                                       String identifier,
                                       OrgIdentifierType identifierType,
                                       Long userId,
                                       List<OrgUserAction> actions,
                                       String purpose,
                                       Duration ttl,
                                       String stage) {
        return generateActionToken(organisation, identifier, identifierType, userId, actions, purpose, ttl,
                stage, null);
    }

    private String generateActionToken(Organisation organisation,
                                       String identifier,
                                       OrgIdentifierType identifierType,
                                       Long userId,
                                       List<OrgUserAction> actions,
                                       String purpose,
                                       Duration ttl,
                                       String stage,
                                       String binding) {
        Instant now = Instant.now();
        Duration tokenTtl = ttl != null ? ttl : ACTION_TOKEN_TTL;
        var builder = Jwts.builder()
                .subject(userId != null ? String.valueOf(userId) : (identifier != null ? identifier : ""))
                .issuer(properties.issuer())
                .claim(CLAIM_STAGE, stage)
                .claim(CLAIM_ORG_ID, organisation.getId())
                .claim(CLAIM_ORG_SLUG, organisation.getSlug())
                .claim(CLAIM_IDENTIFIER, identifier != null ? identifier : "")
                .claim(CLAIM_ACTIONS, actions != null ? actions.stream().map(Enum::name).toList() : List.of())
                .claim(CLAIM_TYPE, TYPE_ACTION_TOKEN)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(tokenTtl)));
        if (identifierType != null) {
            builder.claim(CLAIM_IDENTIFIER_TYPE, identifierType.name());
        }
        if (purpose != null) {
            builder.claim(CLAIM_PURPOSE, purpose);
        }
        if (binding != null) {
            builder.claim(CLAIM_BINDING, binding);
        }
        return builder.signWith(tokenKeys.actionTokenKey(), Jwts.SIG.HS256).compact();
    }

    public Claims parseActionToken(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Action token is blank");
        }
        Claims claims = Jwts.parser()
                .verifyWith(tokenKeys.actionTokenKey())
                .requireIssuer(properties.issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!TYPE_ACTION_TOKEN.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("Not an action token");
        }
        return claims;
    }

    /** Stage of a parsed action token, or null for tokens without one. */
    public static String stageOf(Claims claims) {
        return claims.get(CLAIM_STAGE, String.class);
    }

    /** User id of a gated/challenge action token issued for {@code organisationId},
     * or null when the token is of another stage, organisation or names no user. */
    public static Long sessionUserIdOf(Claims claims, Long organisationId) {
        String stage = stageOf(claims);
        if (!STAGE_GATED.equals(stage) && !STAGE_CHALLENGE.equals(stage)) {
            return null;
        }
        Long tokenOrg = orgIdOf(claims);
        if (tokenOrg == null || !tokenOrg.equals(organisationId)) {
            return null;
        }
        String sub = claims.getSubject();
        return sub != null && sub.matches("\\d{1,16}") ? Long.valueOf(sub) : null;
    }

    /** The {@code orgId} claim as a Long (JSON numbers may parse as Integer). */
    public static Long orgIdOf(Claims claims) {
        Object raw = claims.get(CLAIM_ORG_ID);
        return raw instanceof Number n ? n.longValue() : null;
    }

    public String generateAccessToken(OrganisationUser user, OrganisationSigningKey signingKey,
                                      Duration accessTokenTtl) {
        return generateAccessToken(user, signingKey, accessTokenTtl, List.of());
    }

    public String generateAccessToken(OrganisationUser user, OrganisationSigningKey signingKey,
                                      Duration accessTokenTtl,
                                      List<OrgUserAction> actions) {
        Instant now = Instant.now();
        RSAPrivateKey privateKey = orgKeyService.privateKeyOf(signingKey);
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .issuer(properties.issuer())
                // Downstream services must accept only their own organisation's
                // tokens; the audience names it so standard JWT libraries
                // (audience check) enforce that boundary.
                .audience().add(audienceOf(user.getOrganisation().getId())).and()
                .claim(CLAIM_ORG_ID, user.getOrganisation().getId())
                .claim(CLAIM_ORG_SLUG, user.getOrganisation().getSlug())
                .claim(CLAIM_ROLES, user.getRoles().stream().map(role -> role.getName()).toList())
                .claim(CLAIM_DATA_HASH, user.getDataHash())
                .claim(CLAIM_EMAIL_VERIFIED, user.isEmailVerified())
                .claim(CLAIM_PHONE_VERIFIED, user.isPhoneVerified())
                .claim(CLAIM_ACTIONS, actions != null ? actions.stream().map(Enum::name).toList() : List.of())
                .claim(CLAIM_TYPE, TYPE_ORG_ACCESS)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(accessTokenTtl)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .header().keyId(signingKey.getKid()).and()
                .compact();
    }

    /**
     * Verifies the token with the organisation's key selected by the JWT
     * header's {@code kid}. Throws {@link JwtException} for any
     * invalid/expired/tampered token or unknown key.
     */
    public Claims parseAccessToken(String token) {
        String kid = extractKid(token);
        OrganisationSigningKey signingKey;
        try {
            signingKey = orgKeyService.findByKid(kid);
        } catch (ResourceNotFoundException e) {
            throw new JwtException("Unknown signing key: " + kid, e);
        }
        RSAPublicKey publicKey = orgKeyService.publicKeyOf(signingKey);
        Claims claims = Jwts.parser()
                .verifyWith(publicKey)
                .requireIssuer(properties.issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!TYPE_ORG_ACCESS.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("Not an organisation access token");
        }
        // The key belongs to exactly one organisation; the token must claim
        // that same organisation (and, when present, be issued for it).
        Long keyOrg = signingKey.getOrganisation().getId();
        if (!keyOrg.equals(orgIdOf(claims))) {
            throw new JwtException("Token organisation does not match its signing key");
        }
        var audience = claims.getAudience();
        if (audience != null && !audience.isEmpty() && !audience.contains(audienceOf(keyOrg))) {
            throw new JwtException("Token was issued for another audience");
        }
        return claims;
    }

    private String extractKid(String token) {
        // Read only the (unsigned) JOSE header - no signature verification here,
        // that happens below against the key the kid selects. The first segment
        // is base64url-decoded and parsed as JSON so a kid value containing
        // quotes/escapes cannot break the scan (jjwt's parse() refuses signed
        // tokens without a key, so the header can't be read through the parser).
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                throw new JwtException("Token is malformed");
            }
            JsonNode header = objectMapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
            JsonNode kidNode = header.get("kid");
            String kid = kidNode == null ? null : kidNode.asString();
            if (kid == null || kid.isEmpty()) {
                throw new JwtException("Token header has no kid");
            }
            return kid;
        } catch (JwtException e) {
            throw e;
        } catch (Exception e) {
            throw new JwtException("Token header is malformed", e);
        }
    }
}
