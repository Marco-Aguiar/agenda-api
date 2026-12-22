package com.agenda_api.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class AppConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Libera o frontend em desenvolvimento (Vite na 5173, ou outra origem configurada). */
    @Bean
    WebMvcConfigurer corsConfigurer(
            @Value("${agenda.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String origins) {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                        .allowedOrigins(origins.split(","))
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                        .allowedHeaders("*");
            }
        };
    }
}
