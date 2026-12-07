package com.productstore.platform.services;

import com.productstore.platform.util.RefCodes;
import com.productstore.platform.config.EnvFlags;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.productstore.platform.entities.OrderEntity;
import com.productstore.platform.entities.SalonBookingEntity;
import com.productstore.platform.entities.ShopSettingsEntity;
import com.productstore.platform.entities.TenantEntity;
import com.productstore.platform.repositories.ShopSettingsRepository;
import com.productstore.platform.repositories.TenantRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class MerchantNotificationService {
  private static final Logger log = LoggerFactory.getLogger(MerchantNotificationService.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final DateTimeFormatter BOOKING_TIME_FMT =
      DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Africa/Johannesburg"));

  private final TenantRepository tenants;
  private final ShopSettingsRepository shopSettings;
  private final InAppNotificationService inAppNotifications;
  private final MerchantSubscriptionService subscriptions;
  private final PlatformFeatureService platformFeatures;
  private final EmailFromAddressResolver fromAddressResolver;
  private final String sendgridApiKey;
  private final String sendgridApiUrl;
  private final boolean whatsappEnabled;
  private final String twilioAccountSid;
  private final String twilioAuthToken;
  private final String twilioWhatsappFrom;
  private final String twilioFromNumber;
  private final String twilioMessagingServiceSid;
  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

  public MerchantNotificationService(
      TenantRepository tenants,
      ShopSettingsRepository shopSettings,
      InAppNotificationService inAppNotifications,
      MerchantSubscriptionService subscriptions,
      EmailFromAddressResolver fromAddressResolver,
      @Value("${sendgrid.apiKey:}") String sendgridApiKey,
      @Value("${app.twilio.sendgrid.api-url:https://api.sendgrid.com/v3/mail/send}") String sendgridApiUrl,
      @Value("${app.whatsapp.enabled:false}") String whatsappEnabled,
      @Value("${app.twilio.whatsapp.account-sid:}") String twilioAccountSid,
      @Value("${app.twilio.whatsapp.auth-token:}") String twilioAuthToken,
      @Value("${app.twilio.whatsapp.from:}") String twilioWhatsappFrom,
      @Value("${app.twilio.sms.from:}") String twilioFromNumber,
      @Value("${app.twilio.sms.messaging-service-sid:}") String twilioMessagingServiceSid,
      PlatformFeatureService platformFeatures) {
    this.tenants = tenants;
    this.shopSettings = shopSettings;
    this.inAppNotifications = inAppNotifications;
    this.subscriptions = subscriptions;
    this.fromAddressResolver = fromAddressResolver;
    this.sendgridApiKey = sendgridApiKey == null ? "" : sendgridApiKey.trim();
    this.sendgridApiUrl = sendgridApiUrl == null ? "" : sendgridApiUrl.trim();
    this.whatsappEnabled = EnvFlags.parse(whatsappEnabled, false);
    this.twilioAccountSid = twilioAccountSid == null ? "" : twilioAccountSid.trim();
    this.twilioAuthToken = twilioAuthToken == null ? "" : twilioAuthToken.trim();
    this.twilioWhatsappFrom = twilioWhatsappFrom == null ? "" : twilioWhatsappFrom.trim();
    this.twilioFromNumber = twilioFromNumber == null ? "" : twilioFromNumber.trim();
    this.twilioMessagingServiceSid = twilioMessagingServiceSid == null ? "" : twilioMessagingServiceSid.trim();
    this.platformFeatures = platformFeatures;
  }

  public void notifyOrderPlaced(UUID tenantId, OrderEntity order) {
    if (tenantId == null || order == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    ShopSettingsEntity s = shopSettings.findByTenantId(tenantId).orElse(null);
    String subject = "New order placed: " + RefCodes.shortRef(order.id);
    String msg =
        "New order placed for " + tenant.name + ".\n"
            + "Order: "
            + RefCodes.shortRef(order.id)
            + "\n"
            + "Customer: "
            + safe(order.customerName)
            + "\n"
            + "Total: R"
            + (order.totalZar == null ? "0.00" : order.totalZar.toPlainString())
            + "\n"
            + "Placed at: "
            + BOOKING_TIME_FMT.format(Instant.now());

    sendNotification(
        safe(s == null ? "" : s.contactEmail),
        safe(s == null ? "" : s.contactPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.INFO);
    sendNotification(
        safe(order.customerEmail),
        safe(order.customerPhone),
        "Order received: " + RefCodes.shortRef(order.id),
        msg,
        tenant,
        EmailPurpose.NO_REPLY);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "ORDER_PLACED", "ORDER", order.id.toString());
  }

  public void notifyOrderNeedsManualEftReview(UUID tenantId, OrderEntity order) {
    if (tenantId == null || order == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    ShopSettingsEntity s = shopSettings.findByTenantId(tenantId).orElse(null);
    String subject = "EFT requires manual review: " + RefCodes.shortRef(order.id);
    String msg =
        "An EFT proof needs manual verification.\n"
            + "Order: "
            + RefCodes.shortRef(order.id)
            + "\n"
            + "Customer: "
            + safe(order.customerName)
            + "\n"
            + "Reference: "
            + safe(order.paymentReferenceDeclared);
    sendNotification(
        safe(s == null ? "" : s.contactEmail),
        safe(s == null ? "" : s.contactPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.BILLING);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "ORDER_EFT_REVIEW", "ORDER", order.id.toString());
  }

  public void notifyBookingPlaced(UUID tenantId, SalonBookingEntity booking) {
    if (tenantId == null || booking == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    ShopSettingsEntity s = shopSettings.findByTenantId(tenantId).orElse(null);
    String when = booking.startAt == null ? "" : BOOKING_TIME_FMT.format(booking.startAt);
    String subject = "New booking placed: " + RefCodes.shortRef(booking.id);
    String msg =
        "New booking placed for " + tenant.name + ".\n"
            + "Booking: "
            + RefCodes.shortRef(booking.id)
            + "\n"
            + "Customer: "
            + safe(booking.customerName)
            + "\n"
            + "Time: "
            + when;
    sendNotification(
        safe(s == null ? "" : s.contactEmail),
        safe(s == null ? "" : s.contactPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.INFO);
    sendNotification(
        safe(booking.customerEmail),
        safe(booking.customerPhone),
        "Booking received: " + RefCodes.shortRef(booking.id),
        msg,
        tenant,
        EmailPurpose.NO_REPLY);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "BOOKING_PLACED", "SALON_BOOKING", booking.id.toString());
  }

  public void notifyBookingNeedsManualEftReview(UUID tenantId, SalonBookingEntity booking) {
    if (tenantId == null || booking == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    ShopSettingsEntity s = shopSettings.findByTenantId(tenantId).orElse(null);
    String subject = "Booking EFT requires manual review: " + RefCodes.shortRef(booking.id);
    String msg =
        "A booking EFT proof needs manual verification.\n"
            + "Booking: "
            + RefCodes.shortRef(booking.id)
            + "\n"
            + "Customer: "
            + safe(booking.customerName)
            + "\n"
            + "Reference: "
            + safe(booking.paymentReferenceDeclared);
    sendNotification(
        safe(s == null ? "" : s.contactEmail),
        safe(s == null ? "" : s.contactPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.BILLING);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "BOOKING_EFT_REVIEW", "SALON_BOOKING", booking.id.toString());
  }

  public void notifyOrderPaid(UUID tenantId, OrderEntity order) {
    if (tenantId == null || order == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    String subject = "Payment received: " + RefCodes.shortRef(order.id);
    String msg =
        "Your order is paid and the store is processing it.\n"
            + "Order: "
            + RefCodes.shortRef(order.id)
            + "\n"
            + "Track it with your email and this order reference.";
    sendNotification(
        safe(order.customerEmail),
        safe(order.customerPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.NO_REPLY);
    inAppNotifications.notifyTenantStaff(
        tenantId, "Order paid: " + RefCodes.shortRef(order.id), msg, "ORDER_PAID", "ORDER", order.id.toString());
  }

  public void notifyOrderFulfillmentChanged(UUID tenantId, OrderEntity order) {
    if (tenantId == null || order == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    OrderEntity.FulfillmentStatus f = OrderEntity.effectiveFulfillment(order);
    String label = fulfillmentCustomerLabel(order, f);
    String subject = "Order update: " + label;
    String msg =
        "Order "
            + RefCodes.shortRef(order.id)
            + " is now: "
            + label
            + ".\n"
            + "Track with the email you used at checkout.";
    sendNotification(
        safe(order.customerEmail),
        safe(order.customerPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.NO_REPLY);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "ORDER_FULFILLMENT", "ORDER", order.id.toString());
  }

  public void notifyBookingStatusChanged(UUID tenantId, SalonBookingEntity booking) {
    if (tenantId == null || booking == null) return;
    TenantEntity tenant = tenants.findById(tenantId).orElse(null);
    if (tenant == null) return;
    String label = bookingStatusCustomerLabel(booking.status);
    String subject = "Booking update: " + label;
    String msg = "Booking " + RefCodes.shortRef(booking.id) + " is now: " + label + ".";
    sendNotification(
        safe(booking.customerEmail),
        safe(booking.customerPhone),
        subject,
        msg,
        tenant,
        EmailPurpose.NO_REPLY);
    inAppNotifications.notifyTenantStaff(
        tenantId, subject, msg, "BOOKING_STATUS", "SALON_BOOKING", booking.id.toString());
  }

  private static String fulfillmentCustomerLabel(
      OrderEntity order, OrderEntity.FulfillmentStatus f) {
    if (f == OrderEntity.FulfillmentStatus.completed) return "Completed";
    if (f == OrderEntity.FulfillmentStatus.ready) {
      return order != null && order.deliveryType == OrderEntity.DeliveryType.delivery
          ? "Out for delivery"
          : "Ready for pickup";
    }
    if (f == OrderEntity.FulfillmentStatus.processing) return "Processing";
    return "Updated";
  }

  private static String bookingStatusCustomerLabel(SalonBookingEntity.Status s) {
    if (s == SalonBookingEntity.Status.confirmed) return "Paid / confirmed";
    if (s == SalonBookingEntity.Status.in_progress) return "In progress";
    if (s == SalonBookingEntity.Status.completed) return "Completed";
    if (s == SalonBookingEntity.Status.cancelled) return "Cancelled";
    return "Pending";
  }

  private void sendNotification(
      String toEmail,
      String toPhone,
      String subject,
      String message,
      TenantEntity tenant,
      EmailPurpose emailPurpose) {
    if (isEmailAlertsAllowed(tenant)) {
      sendEmail(toEmail, subject, message, emailPurpose);
    }
    if (isWhatsappAllowed(tenant)) {
      sendWhatsapp(toPhone, message);
    } else {
      sendSms(toPhone, message);
    }
  }

  /**
   * Platform transactional email (password reset, etc.). Bypasses merchant subscription gating.
   */
  public void sendTransactionalEmail(
      String toEmail, String subject, String message, EmailPurpose emailPurpose) {
    sendEmail(toEmail, subject, message, emailPurpose == null ? EmailPurpose.NO_REPLY : emailPurpose);
  }

  private void sendEmail(
      String toEmail, String subject, String message, EmailPurpose emailPurpose) {
    String to = safe(toEmail);
    if (to.isBlank() || sendgridApiKey.isBlank() || sendgridApiUrl.isBlank()) return;
    try {
      String body = sendgridBody(fromAddressResolver.resolve(emailPurpose), to, subject, message);
      HttpRequest req =
          HttpRequest.newBuilder()
              .uri(URI.create(sendgridApiUrl))
              .timeout(Duration.ofSeconds(10))
              .header("Authorization", "Bearer " + sendgridApiKey)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
              .build();
      HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() < 200 || res.statusCode() >= 300) {
        log.warn("sendgrid email failed for {} status={}", to, res.statusCode());
      }
    } catch (Exception e) {
      log.warn("email notification failed for {}: {}", to, e.getMessage());
    }
  }

  private void sendSms(String rawPhone, String message) {
    String to = normalizePhone(rawPhone);
    if (to.isBlank() || twilioAccountSid.isBlank() || twilioAuthToken.isBlank()) return;
    if (!platformOn(PlatformFeatureService.SMS_ALERTS)) return;
    if (twilioFromNumber.isBlank() && twilioMessagingServiceSid.isBlank()) return;
    String formBody = "To=" + url(to) + "&Body=" + url(message);
    if (!twilioMessagingServiceSid.isBlank()) {
      formBody += "&MessagingServiceSid=" + url(twilioMessagingServiceSid);
    } else {
      formBody += "&From=" + url(twilioFromNumber);
    }
    postTwilioMessage(formBody, to, "sms");
  }

  private void sendWhatsapp(String rawPhone, String message) {
    String to = normalizePhone(rawPhone);
    if (to.isBlank() || !whatsappEnabled || twilioAccountSid.isBlank() || twilioAuthToken.isBlank()) return;
    String twilioTo = "whatsapp:" + to;
    String twilioFrom = normalizeTwilioFrom(twilioWhatsappFrom);
    if (twilioFrom.isBlank()) return;
    String formBody =
        "To="
            + url(twilioTo)
            + "&From="
            + url(twilioFrom)
            + "&Body="
            + url(message);
    postTwilioMessage(formBody, to, "whatsapp");
  }

  private void postTwilioMessage(String formBody, String to, String channel) {
    try {
      String url = "https://api.twilio.com/2010-04-01/Accounts/" + twilioAccountSid + "/Messages.json";
      String basic =
          Base64.getEncoder()
              .encodeToString((twilioAccountSid + ":" + twilioAuthToken).getBytes(StandardCharsets.UTF_8));
      HttpRequest req =
          HttpRequest.newBuilder()
              .uri(URI.create(url))
              .timeout(Duration.ofSeconds(10))
              .header("Authorization", "Basic " + basic)
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
              .build();
      HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() < 200 || res.statusCode() >= 300) {
        log.warn("{} notification failed for {} status={}", channel, to, res.statusCode());
      }
    } catch (Exception e) {
      log.warn("{} notification failed for {}: {}", channel, to, e.getMessage());
    }
  }

  private boolean platformOn(String key) {
    return platformFeatures == null || platformFeatures.isEnabled(key);
  }

  private boolean isEmailAlertsAllowed(TenantEntity tenant) {
    if (tenant == null || tenant.id == null) return false;
    if (!platformOn(PlatformFeatureService.EMAIL_ALERTS)) return false;
    try {
      return subscriptions.grantsFeature(tenant.id, "emailAlerts");
    } catch (Exception e) {
      return false;
    }
  }

  private boolean isWhatsappAllowed(TenantEntity tenant) {
    if (tenant == null || tenant.id == null) return false;
    if (!platformOn(PlatformFeatureService.WHATSAPP_ALERTS)) return false;
    try {
      return subscriptions.grantsFeature(tenant.id, "whatsapp");
    } catch (Exception e) {
      return false;
    }
  }

  private static String normalizeTwilioFrom(String from) {
    String n = normalizePhone(from);
    if (n.isBlank()) return "";
    return "whatsapp:" + n;
  }

  private static String normalizePhone(String rawPhone) {
    String p = safe(rawPhone).replaceAll("\\s+", "");
    if (p.startsWith("00")) p = "+" + p.substring(2);
    if (p.startsWith("0")) p = "+27" + p.substring(1);
    if (!p.startsWith("+")) p = "+" + p.replaceAll("[^0-9]", "");
    return p.matches("^\\+[0-9]{8,20}$") ? p : "";
  }

  private static String safe(String s) {
    return s == null ? "" : s.trim();
  }

  /**
   * SendGrid v3 mail/send body. Serialized by Jackson so every control character (tabs, etc.) in
   * customer-supplied text is escaped correctly instead of producing invalid JSON.
   */
  static String sendgridBody(String from, String to, String subject, String message)
      throws JsonProcessingException {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("from", Map.of("email", text(from)));
    body.put("personalizations", List.of(Map.of("to", List.of(Map.of("email", text(to))))));
    body.put("subject", text(subject));
    Map<String, Object> content = new LinkedHashMap<>();
    content.put("type", "text/plain");
    content.put("value", text(message));
    body.put("content", List.of(content));
    return JSON.writeValueAsString(body);
  }

  private static String text(String s) {
    return (s == null ? "" : s).replace("\r", "");
  }

  private static String url(String s) {
    String t = s == null ? "" : s;
    return java.net.URLEncoder.encode(t, StandardCharsets.UTF_8);
  }
}
