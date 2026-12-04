package com.sanosysalvos.ms_alertas.config;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kinesis.KinesisClient;

/**
 * Cliente de Kinesis para el administrador de mensajería (crear, modificar y
 * borrar streams). Mismo criterio que SqsConfig y SnsConfig.
 */
@Configuration
public class KinesisConfig {

    @Bean(destroyMethod = "close")
    KinesisClient kinesisClient(
            @Value("${aws.region}") String region,
            @Value("${aws.endpoint-override:}") String endpointOverride) {
        var builder = KinesisClient.builder().region(Region.of(region));

        // Solo en Docker local, para apuntar a LocalStack en vez de AWS real
        if (!endpointOverride.isBlank()) {
            builder.endpointOverride(URI.create(endpointOverride))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create("test", "test")));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }

        return builder.build();
    }
}
