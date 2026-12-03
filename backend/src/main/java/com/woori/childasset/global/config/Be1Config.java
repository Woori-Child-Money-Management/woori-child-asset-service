package com.woori.childasset.global.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.woori.childasset.consent.domain.ConsentPolicyProperties;

@Configuration
@EnableConfigurationProperties(ConsentPolicyProperties.class)
public class Be1Config {
}
