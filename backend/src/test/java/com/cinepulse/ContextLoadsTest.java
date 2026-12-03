package com.cinepulse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("foundation-smoke")
class ContextLoadsTest {

    @Test
    void contextLoads() {
    }
}
