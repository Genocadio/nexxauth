package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserEmail;
import com.nexxserve.nexxauth.entity.OrganisationUserFieldValue;
import com.nexxserve.nexxauth.entity.OrganisationUserPhone;
import com.nexxserve.nexxauth.exception.BadRequestException;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;

/**
 * Which users of an organisation a list shows, decided in the database:
 * a state ({@code all}, {@code active}, {@code deactivated}, {@code deleted})
 * and free text matched, case-insensitively, against names, username, every
 * email and phone, and custom field values.
 */
final class OrganisationUserSearch {

    private static final char ESCAPE = '\\';

    private OrganisationUserSearch() {
    }

    static Specification<OrganisationUser> of(Long organisationId, String status, String search) {
        Specification<OrganisationUser> inOrganisation =
                (root, query, cb) -> cb.equal(root.get("organisation").get("id"), organisationId);
        return inOrganisation.and(inState(status)).and(matching(search));
    }

    private static Specification<OrganisationUser> inState(String status) {
        String state = status == null || status.isBlank() ? "all" : status.trim().toLowerCase(Locale.ROOT);
        return switch (state) {
            case "all" -> Specification.unrestricted();
            case "active" -> (root, query, cb) -> cb.and(cb.isNull(root.get("deletedAt")), cb.isTrue(root.get("enabled")));
            case "deactivated" -> (root, query, cb) ->
                    cb.and(cb.isNull(root.get("deletedAt")), cb.isFalse(root.get("enabled")));
            case "deleted" -> (root, query, cb) -> cb.isNotNull(root.get("deletedAt"));
            default -> throw new BadRequestException("status must be all, active, deactivated or deleted");
        };
    }

    private static Specification<OrganisationUser> matching(String search) {
        if (search == null || search.isBlank()) {
            return Specification.unrestricted();
        }
        String pattern = "%" + escape(search.trim().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                like(cb, root.get("firstName"), pattern),
                like(cb, root.get("lastName"), pattern),
                like(cb, root.get("username"), pattern),
                cb.exists(addressMatch(root, query.subquery(Long.class), OrganisationUserEmail.class, "email",
                        cb, pattern)),
                cb.exists(addressMatch(root, query.subquery(Long.class), OrganisationUserPhone.class, "phone",
                        cb, pattern)),
                cb.exists(fieldValueMatch(root, query.subquery(Long.class), cb, pattern)));
    }

    /** Any email or phone row of the user whose {@code column} matches. */
    private static <A> Subquery<Long> addressMatch(Root<OrganisationUser> user, Subquery<Long> subquery,
                                                   Class<A> type, String column, CriteriaBuilder cb,
                                                   String pattern) {
        Root<A> address = subquery.from(type);
        return subquery.select(address.get("id")).where(
                cb.equal(address.get("user"), user),
                like(cb, address.get(column), pattern));
    }

    private static Subquery<Long> fieldValueMatch(Root<OrganisationUser> user, Subquery<Long> subquery,
                                                  CriteriaBuilder cb, String pattern) {
        Root<OrganisationUserFieldValue> value = subquery.from(OrganisationUserFieldValue.class);
        return subquery.select(value.get("id")).where(
                cb.equal(value.get("userId"), user.get("id")),
                like(cb, value.get("fieldValue"), pattern));
    }

    private static Predicate like(CriteriaBuilder cb, Expression<String> column, String pattern) {
        return cb.like(cb.lower(column), pattern, ESCAPE);
    }

    /** The search text taken literally: {@code %} and {@code _} are not wildcards. */
    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
