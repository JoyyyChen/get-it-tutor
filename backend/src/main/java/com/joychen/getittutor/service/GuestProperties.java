package com.joychen.getittutor.service;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.guest")
public class GuestProperties {

    private long ttlHours = 24;

    private int rateLimitPerMinute = 10;
}
