package com.campuslearn;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CampusLearn AI 业务单体启动类。
 *
 * <p>模块边界见 {@code AGENTS.md} §3.1：controller → service → mapper，模块间只通过 Service 接口调用。
 */
@SpringBootApplication
public class CampusLearnApplication {

    public static void main(String[] args) {
        SpringApplication.run(CampusLearnApplication.class, args);
    }
}
