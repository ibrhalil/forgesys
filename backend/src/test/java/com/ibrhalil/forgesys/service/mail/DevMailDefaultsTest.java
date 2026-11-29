package com.ibrhalil.forgesys.service.mail;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * K-62 amend 6: the dev yaml defaults to the project's own mail server (only the password is
 * supplied) and stays overridable per variable — E2E relies on the override to keep targeting Mailpit.
 */
class DevMailDefaultsTest {

    private PropertyResolver resolve(Map<String, Object> env) throws IOException {
        List<PropertySource<?>> yaml = new YamlPropertySourceLoader()
                .load("application-dev", new ClassPathResource("application-dev.yaml"));
        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new MapPropertySource("env", env));
        yaml.forEach(sources::addLast);
        return new PropertySourcesPropertyResolver(sources);
    }

    @Test
    void defaultsAreTheProjectMailServerWithImplicitTlsAndLogin() throws IOException {
        PropertyResolver props = resolve(Map.of());

        assertThat(props.getProperty("spring.mail.host")).isEqualTo("mail.aydn.dev");
        assertThat(props.getProperty("spring.mail.port")).isEqualTo("465");
        assertThat(props.getProperty("spring.mail.username")).isEqualTo("forgesys@aydn.dev");
        assertThat(props.getProperty("spring.mail.properties.mail.smtp.auth")).isEqualTo("true");
        assertThat(props.getProperty("spring.mail.properties.mail.smtp.ssl.enable")).isEqualTo("true");
        assertThat(props.getProperty("spring.mail.properties.mail.smtp.starttls.enable")).isEqualTo("false");
    }

    @Test
    void thePasswordIsNeverDefaultedAndComesFromTheEnvironment() throws IOException {
        assertThat(resolve(Map.of()).getProperty("spring.mail.password")).isEmpty();
        assertThat(resolve(Map.of("MAIL_PASSWORD", "from-env")).getProperty("spring.mail.password"))
                .isEqualTo("from-env");
    }

    @Test
    void devYamlImportsTheMachineDotEnvBeforeTheSecrets() throws IOException {
        PropertySource<?> yaml = new YamlPropertySourceLoader()
                .load("application-dev", new ClassPathResource("application-dev.yaml")).get(0);

        // the IDE backend does not see Compose's .env on its own; the [.properties] hint is mandatory
        // (extensionless file), and the secrets come last so they win a key clash
        assertThat(yaml.getProperty("spring.config.import[0]")).isEqualTo("optional:file:.env[.properties]");
        assertThat(yaml.getProperty("spring.config.import[1]")).isEqualTo("optional:configtree:infra/secrets/");
    }

    @Test
    void aDotEnvFileSuppliesThePasswordThroughTheDevPlaceholders(@TempDir Path dir) throws IOException {
        assumeThat(System.getenv("MAIL_PASSWORD")).as("a shell MAIL_PASSWORD would beat the file").isNull();
        Path dotEnv = Files.writeString(dir.resolve(".env"),
                "# Compose-style comment\nMAIL_HOST=relay.example.com\nMAIL_PASSWORD=from-dotenv\n");

        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(EmptyConfig.class)
                .web(WebApplicationType.NONE)
                .profiles("dev")
                .run("--spring.config.import=optional:file:" + dotEnv + "[.properties]", "--logging.file.name=")) {
            assertThat(ctx.getEnvironment().getProperty("spring.mail.password")).isEqualTo("from-dotenv");
            assertThat(ctx.getEnvironment().getProperty("spring.mail.host")).isEqualTo("relay.example.com");
        }
    }

    @Configuration
    static class EmptyConfig {
    }

    @Test
    void e2eMailpitOverridesWinIncludingAnEmptyUsername() throws IOException {
        PropertyResolver props = resolve(Map.of(
                "MAIL_HOST", "localhost",
                "MAIL_PORT", "1025",
                "MAIL_SMTP_AUTH", "false",
                "MAIL_SMTP_SSL", "false",
                "MAIL_SMTP_STARTTLS", "false",
                "MAIL_USERNAME", "",
                "MAIL_PASSWORD", ""));

        assertThat(props.getProperty("spring.mail.host")).isEqualTo("localhost");
        assertThat(props.getProperty("spring.mail.port")).isEqualTo("1025");
        assertThat(props.getProperty("spring.mail.username")).isEmpty();
        assertThat(props.getProperty("spring.mail.properties.mail.smtp.auth")).isEqualTo("false");
        assertThat(props.getProperty("spring.mail.properties.mail.smtp.ssl.enable")).isEqualTo("false");
    }
}
