package com.productstore.platform.controllers;

import java.util.Map;
import java.util.UUID;

import com.productstore.platform.services.PlatformHelpContactService;
import com.productstore.platform.services.SupportTicketService;
import com.productstore.platform.services.MerchantAccessService;
import com.productstore.platform.services.PlatformFeatureService;
import com.productstore.platform.services.TenantAccessService;
import com.productstore.platform.services.auth.ApiUserPrincipal;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/m/{merchantSlug}/admin/help")
public class AdminHelpController {
  private final SupportTicketService tickets;
  private final PlatformHelpContactService helpContact;
  private final TenantAccessService tenantAccess;
  private final MerchantAccessService access;
  private final PlatformFeatureService platformFeatures;

  public AdminHelpController(
      SupportTicketService tickets,
      PlatformHelpContactService helpContact,
      TenantAccessService tenantAccess,
      MerchantAccessService access,
      PlatformFeatureService platformFeatures) {
    this.tickets = tickets;
    this.helpContact = helpContact;
    this.tenantAccess = tenantAccess;
    this.access = access;
    this.platformFeatures = platformFeatures;
  }

  @GetMapping("/contact")
  public Map<String, Object> contact(
      @PathVariable String merchantSlug, @AuthenticationPrincipal ApiUserPrincipal principal) {
    var tenant = tenantAccess.requireTenantBySlug(merchantSlug);
    access.requireMember(principal, tenant.id());
    Map<String, Object> out = new java.util.LinkedHashMap<>(helpContact.get());
    out.put("supportTicketsEnabled", platformFeatures.isEnabled(PlatformFeatureService.SUPPORT_TICKETS));
    return out;
  }

  @GetMapping("/tickets")
  public Map<String, Object> listTickets(
      @PathVariable String merchantSlug, @AuthenticationPrincipal ApiUserPrincipal principal) {
    var tenant = tenantAccess.requireTenantBySlug(merchantSlug);
    access.requireMember(principal, tenant.id());
    if (!platformFeatures.isEnabled(PlatformFeatureService.SUPPORT_TICKETS)) {
      return Map.of("tickets", java.util.List.of());
    }
    return Map.of("tickets", tickets.listForTenant(tenant.id()));
  }

  @PostMapping("/tickets")
  public Map<String, Object> createTicket(
      @PathVariable String merchantSlug,
      @AuthenticationPrincipal ApiUserPrincipal principal,
      @RequestBody Map<String, Object> body) {
    var tenant = tenantAccess.requireTenantBySlug(merchantSlug);
    access.requireMember(principal, tenant.id());
    if (!platformFeatures.isEnabled(PlatformFeatureService.SUPPORT_TICKETS)) {
      throw new IllegalArgumentException("not_found");
    }
    String subject = str(body, "subject", "title");
    String message = str(body, "body", "description", "message");
    return tickets.createForMerchant(
        tenant.id(),
        principal.userId(),
        subject,
        message,
        str(body, "category"),
        str(body, "priority"),
        str(body, "contactName"),
        str(body, "contactEmail"),
        str(body, "contactPhone"));
  }

  private static String str(Map<String, Object> body, String... keys) {
    if (body == null || keys == null) return "";
    for (String k : keys) {
      Object v = body.get(k);
      if (v != null && !String.valueOf(v).isBlank()) {
        return String.valueOf(v).trim();
      }
    }
    return "";
  }
}
