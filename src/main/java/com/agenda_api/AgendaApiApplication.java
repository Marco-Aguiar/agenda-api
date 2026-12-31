package com.agenda_api;

import com.agenda_api.common.ProdConfigValidator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AgendaApiApplication {

    public static void main(String[] args) {
        application().run(args);
    }

    public static SpringApplication application() {
        SpringApplication application = new SpringApplication(AgendaApiApplication.class);
        application.addInitializers(new ProdConfigValidator());
        return application;
    }
}
