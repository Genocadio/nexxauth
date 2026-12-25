package com.nexxserve.nexxauth.service.organisation;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationSigningKey;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.OrganisationSigningKeyRepository;
import com.nexxserve.nexxauth.security.jwt.ResealBatch;
import com.nexxserve.nexxauth.security.jwt.SigningKeyCipher;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Manages the RSA key pairs an organisation uses to sign its own access tokens.
 * Keys are stored base64 DER, the private half encrypted at rest
 * ({@link SigningKeyCipher}); the active key signs, retired keys stay in the
 * table so tokens signed before a rotation still verify until they expire, and
 * a revoked key stops verifying at once (compromise response).
 * Parsed keys are cached per {@code kid} (keys are immutable once stored, and
 * rotation is additive), so token verification does not hit the database or
 * re-parse a PEM on every request.
 */
@Service
public class OrgKeyService {

    private static final Logger log = LoggerFactory.getLogger(OrgKeyService.class);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final OrganisationSigningKeyRepository keyRepository;
    private final AuthAuditService audit;
    private final EntityManager entityManager;
    private final SigningKeyCipher cipher;

    private final Cache<String, RSAPublicKey> publicKeys = Caffeine.newBuilder()
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .maximumSize(5_000)
            .build();

    private final Cache<String, RSAPrivateKey> privateKeys = Caffeine.newBuilder()
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .maximumSize(5_000)
            .build();

    /** The key row per {@code kid}, so token verification rarely hits the
     * database. Short-lived so that a revocation made on another instance is
     * honoured here within a minute (the revoking instance drops it at once). */
    private final Cache<String, OrganisationSigningKey> keysByKid = Caffeine.newBuilder()
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .maximumSize(5_000)
            .build();

    /** Kids that are not in the table (forged {@code kid}s): cached misses bound
     * how often unknown kids can turn into a database lookup, so flooding org
     * endpoints with random kids cannot amplify into queries per request. */
    private final Cache<String, Boolean> unknownKids = Caffeine.newBuilder()
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .maximumSize(1_000)
            .build();

    public OrgKeyService(OrganisationSigningKeyRepository keyRepository, AuthAuditService audit,
                         EntityManager entityManager, SigningKeyCipher cipher) {
        this.cipher = cipher;
        this.keyRepository = keyRepository;
        this.audit = audit;
        this.entityManager = entityManager;
    }

    /** The organisation's active signing key, creating one lazily if missing
     * (e.g. organisations created before org auth existed). The lazy creation
     * is double-checked under a lock on the organisation row so concurrent
     * first logins cannot create two active keys. */
    @Transactional
    public OrganisationSigningKey activeKey(Organisation organisation) {
        OrganisationSigningKey key = keyRepository.findByOrganisationIdAndActiveTrue(organisation.getId())
                .orElseGet(() -> createActiveKey(organisation));
        if (!canSign(key)) {
            // The private half cannot be read (encryption key changed): sign
            // with a fresh key. Public keys are plain, so tokens already issued
            // with the unreadable one keep verifying until they expire.
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_KEY_ROTATED, null,
                    organisation.getSlug(), organisation.getId(), "unreadable private key replaced");
            return rotateKey(organisation);
        }
        return key;
    }

    private boolean canSign(OrganisationSigningKey key) {
        try {
            privateKeyOf(key);
            return true;
        } catch (io.jsonwebtoken.JwtException e) {
            return false;
        }
    }

    /**
     * Revokes a key at once: tokens it signed stop verifying (here within a
     * minute on every instance) and it leaves the public key list. Revoking the
     * active key rotates first, so the organisation keeps signing. Signs out
     * everyone whose access token used it; refresh tokens are unaffected and
     * get new access tokens under the new key.
     */
    @Transactional
    public OrganisationSigningKey revokeKey(Organisation organisation, String kid) {
        entityManager.lock(entityManager.merge(organisation), LockModeType.PESSIMISTIC_WRITE);
        OrganisationSigningKey key = keyRepository.findByKid(kid)
                .filter(k -> k.getOrganisation().getId().equals(organisation.getId()))
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation signing key", kid));
        if (key.getRevokedAt() != null) {
            return key;
        }
        boolean wasActive = key.isActive();
        key.setActive(false);
        key.setRevokedAt(Instant.now());
        keyRepository.save(key);
        if (wasActive) {
            save(generate(organisation));
        }
        keysByKid.invalidate(kid);
        publicKeys.invalidate(kid);
        privateKeys.invalidate(kid);
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_KEY_REVOKED, null,
                organisation.getSlug(), organisation.getId(), kid);
        return key;
    }

    private OrganisationSigningKey createActiveKey(Organisation organisation) {
        entityManager.lock(entityManager.merge(organisation), LockModeType.PESSIMISTIC_WRITE);
        return keyRepository.findByOrganisationIdAndActiveTrue(organisation.getId())
                .orElseGet(() -> save(generate(organisation)));
    }

    /** Rotates the signing key: the current one is retired, a fresh one becomes
     * active. The rotation runs under a lock on the organisation row (like lazy
     * creation) so two concurrent rotations cannot both insert an active key. */
    @Transactional
    public OrganisationSigningKey rotateKey(Organisation organisation) {
        entityManager.lock(entityManager.merge(organisation), LockModeType.PESSIMISTIC_WRITE);
        keyRepository.findByOrganisationIdAndActiveTrue(organisation.getId())
                .ifPresent(key -> {
                    key.setActive(false);
                    keyRepository.save(key);
                });
        OrganisationSigningKey key = save(generate(organisation));
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.ORG_KEY_ROTATED, null, organisation.getSlug(), organisation.getId(), null);
        return key;
    }

    /** Keys that still verify (active and retired, not revoked). */
    @Transactional(readOnly = true)
    public List<OrganisationSigningKey> keys(Organisation organisation) {
        return keyRepository.findByOrganisationIdOrderByCreatedAtAsc(organisation.getId()).stream()
                .filter(k -> k.getRevokedAt() == null)
                .toList();
    }

    /**
     * Seals every private key with the current encryption key: legacy
     * plaintext, and keys sealed with a previous key after a rotation. A key no
     * configured encryption key opens is left as is (and replaced when its
     * organisation next signs).
     */
    @Transactional
    public ResealBatch resealPrivateKeys(int page, int size) {
        Page<OrganisationSigningKey> keys = keyRepository.findAll(PageRequest.of(page, size, Sort.by("id")));
        int n = 0;
        for (OrganisationSigningKey key : keys) {
            if (cipher.isCurrent(key.getPrivateKey())) {
                continue;
            }
            try {
                key.setPrivateKey(cipher.reseal(key.getPrivateKey(), key.getKid()));
                n++;
            } catch (GeneralSecurityException e) {
                log.warn("Signing key {} does not open with any configured encryption key; left as is", key.getKid());
            }
        }
        return new ResealBatch(n, keys.hasNext());
    }

    public OrganisationSigningKey findByKid(String kid) {
        if (unknownKids.getIfPresent(kid) != null) {
            throw ResourceNotFoundException.of("Organisation signing key", kid);
        }
        OrganisationSigningKey key = keysByKid.get(kid,
                unknown -> keyRepository.findByKid(unknown).orElse(null));
        if (key == null) {
            unknownKids.put(kid, Boolean.TRUE);
            throw ResourceNotFoundException.of("Organisation signing key", kid);
        }
        if (key.getRevokedAt() != null) {
            throw ResourceNotFoundException.of("Organisation signing key", kid);
        }
        return key;
    }

    public RSAPublicKey publicKeyOf(OrganisationSigningKey key) {
        return publicKeys.get(key.getKid(), ignored -> parsePublicKey(key));
    }

    public RSAPrivateKey privateKeyOf(OrganisationSigningKey key) {
        return privateKeys.get(key.getKid(), ignored -> parsePrivateKey(key));
    }

    private RSAPublicKey parsePublicKey(OrganisationSigningKey key) {
        try {
            byte[] der = Base64.getDecoder().decode(key.getPublicKey());
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            // JwtException (not IllegalStateException) so the JWT auth filter's
            // JwtException catch turns corrupt key material into a logged 401
            // instead of an unhandled 500 escaping the servlet filter.
            throw new io.jsonwebtoken.JwtException("Stored organisation public key is corrupt", e);
        }
    }

    private RSAPrivateKey parsePrivateKey(OrganisationSigningKey key) {
        try {
            byte[] der = Base64.getDecoder().decode(cipher.decrypt(key.getPrivateKey(), key.getKid()));
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new io.jsonwebtoken.JwtException("Stored organisation private key is corrupt", e);
        }
    }

    private OrganisationSigningKey generate(Organisation organisation) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048, SECURE_RANDOM);
            KeyPair pair = generator.generateKeyPair();

            OrganisationSigningKey key = new OrganisationSigningKey();
            key.setOrganisation(organisation);
            key.setKid(UUID.randomUUID().toString().replace("-", "").substring(0, 16));
            key.setPublicKey(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
            key.setPrivateKey(cipher.encrypt(
                    Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()), key.getKid()));
            key.setActive(true);
            return key;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate organisation signing key", e);
        }
    }

    private OrganisationSigningKey save(OrganisationSigningKey key) {
        return keyRepository.save(key);
    }
}
