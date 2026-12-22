package com.projectpilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class PilotApplication {
    public static void main(String[] args) {
        // PostgreSQL images may omit legacy time zone aliases supplied by the host.
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        SpringApplication.run(PilotApplication.class, args);
    }
}
