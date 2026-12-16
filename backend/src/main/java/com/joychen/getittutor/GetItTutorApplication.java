package com.joychen.getittutor;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.joychen.getittutor.mapper")
public class GetItTutorApplication {

    public static void main(String[] args) {
        SpringApplication.run(GetItTutorApplication.class, args);
    }
}
