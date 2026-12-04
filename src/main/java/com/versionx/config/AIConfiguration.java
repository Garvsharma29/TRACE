package com.versionx.config;

import com.versionx.service.AIProvider;
import com.versionx.service.OpenAICompatibleProvider;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(AIProperties.class)
public class AIConfiguration {

    @Bean
    AIProvider aiProvider(RestClient.Builder restClientBuilder, AIProperties properties) {
        int timeout = Math.max(1, Math.min(300, properties.getTimeoutSeconds()));
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeout))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(timeout));
        RestClient restClient = restClientBuilder.clone()
                .requestFactory(requestFactory)
                .build();
        return new OpenAICompatibleProvider(restClient, properties);
    }
}
