package com.versionx.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;

import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.argThat;

class LocalOnlyServerConfigurationTests {

    @Test
    void serverAddressIsAlwaysLoopback() {
        ConfigurableServletWebServerFactory factory = mock(ConfigurableServletWebServerFactory.class);

        new LocalOnlyServerConfiguration().loopbackOnlyServerAddress().customize(factory);

        verify(factory).setAddress(argThat(InetAddress::isLoopbackAddress));
    }
}
