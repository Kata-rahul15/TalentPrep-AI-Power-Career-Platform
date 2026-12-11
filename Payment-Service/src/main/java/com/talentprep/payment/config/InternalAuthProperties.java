package com.talentprep.payment.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "talentprep.internal-auth")
@Getter
@Setter
public class InternalAuthProperties {
    private String sharedToken = "";
    private List<String> allowedServices = List.of("auth-service", "resume-rag-service", "interview-service");
}
