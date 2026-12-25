package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.request.UpdateMemberRoleRequest;
import com.nexxserve.nexxauth.dto.response.PlatformMemberResponse;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.platform.PlatformMemberService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** A platform's members ({@code {accountId}} is the member's account id). */
@RestController
@RequestMapping("/{slug}/members")
public class PlatformMemberController {

    private final PlatformMemberService memberService;

    public PlatformMemberController(PlatformMemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public List<PlatformMemberResponse> list(@PathVariable String slug,
                                             @AuthenticationPrincipal AuthenticatedUser requester) {
        return memberService.list(slug, requester);
    }

    @PatchMapping("/{accountId}")
    @PreAuthorize("hasRole('SUPER_USER')")
    public PlatformMemberResponse changeRole(@PathVariable String slug, @PathVariable Long accountId,
                                             @AuthenticationPrincipal AuthenticatedUser requester,
                                             @Valid @RequestBody UpdateMemberRoleRequest request) {
        return memberService.changeRole(slug, accountId, request.role(), requester);
    }

    /** Leaves the platform (any member). */
    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable String slug, @AuthenticationPrincipal AuthenticatedUser requester) {
        memberService.leave(slug, requester);
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPER_USER')")
    public void remove(@PathVariable String slug, @PathVariable Long accountId,
                       @AuthenticationPrincipal AuthenticatedUser requester) {
        memberService.remove(slug, accountId, requester);
    }
}
