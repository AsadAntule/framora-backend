package com.framora;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:framoratest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class FramoraApplicationTests {

    @Test
    void contextLoads() {
        // Verifies that without any active profile specified, ApplicationContext defaults to H2 and loads cleanly
    }
}
