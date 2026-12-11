package com.talentprep.payment.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class PaymentHttpClientConfig {

    @Bean(name = "razorpayRestClient")
    public RestClient razorpayRestClient(RazorpayProperties razorpayProperties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(razorpayProperties.getConnectTimeoutMs());
        factory.setReadTimeout(razorpayProperties.getReadTimeoutMs());
        return RestClient.builder()
                .baseUrl(razorpayProperties.getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @Bean(name = "authServiceRestClient")
    public RestClient authServiceRestClient(
            @Value("${talentprep.auth-service.base-url:http://localhost:8081}") String baseUrl,
            @Value("${talentprep.auth-service.connect-timeout-ms:5000}") int connectTimeoutMs,
            @Value("${talentprep.auth-service.read-timeout-ms:8000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Bean(name = "resumeServiceRestClient")
    public RestClient resumeServiceRestClient(
            @Value("${talentprep.resume-service.base-url:http://localhost:8082}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(6000);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Bean(name = "interviewServiceRestClient")
    public RestClient interviewServiceRestClient(
            @Value("${talentprep.interview-service.base-url:http://localhost:8083}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(6000);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
