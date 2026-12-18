package de.tum.cit.artemis.push;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the delivery priorities that the shipped application.properties sets. They take precedence over the @Value
 * defaults in the services, so they are what applies in production unless something overrides them, for example an
 * environment variable. The file is read directly, so environment variables on the build machine cannot influence the
 * result.
 */
class ApplicationPropertiesTest {

    @Test
    void shipsImmediateDeliveryPriorities() throws IOException {
        Properties properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertThat(properties.getProperty("firebase.android-priority")).isEqualTo("high");
        assertThat(properties.getProperty("apns.alert-priority")).isEqualTo("10");
    }
}
