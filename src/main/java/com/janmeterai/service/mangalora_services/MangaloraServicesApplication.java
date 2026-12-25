package com.janmeterai.service.mangalora_services;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.boot.persistence.autoconfigure.EntityScan(basePackageClasses = com.janmeterai.service.shared.UserEntity.class)
@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class MangaloraServicesApplication {

    public static void main(String[] args) {
        SpringApplication.run(MangaloraServicesApplication.class, args);
    }

}
