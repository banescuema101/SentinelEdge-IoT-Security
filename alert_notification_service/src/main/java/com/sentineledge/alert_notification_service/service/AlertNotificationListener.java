package com.sentineledge.alert_notification_service.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import org.springframework.beans.factory.annotation.Value;

// alert notification listener
// It listens, waits for messages (from Redis) and sends the email through Gmail
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertNotificationListener {
    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${app.alert.recipient}")
    private String toEmail;

    public void handleAlertMessage(String message) {
        log.info("Received alert from Redis: {}", message);
        SimpleMailMessage mailMessage = new SimpleMailMessage();

        mailMessage.setFrom(fromEmail);
        mailMessage.setTo(toEmail);
        mailMessage.setSubject("[SentinelEdge-IoT] Security Alert Triggered");
        mailMessage.setText("A security event occurred in SentinelEdge-IoT:\n\n" + message);

        mailSender.send(mailMessage);
        log.info("Alert email sent to {}", toEmail);
    }
}
