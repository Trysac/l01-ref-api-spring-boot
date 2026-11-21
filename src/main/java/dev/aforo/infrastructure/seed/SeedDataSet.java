package dev.aforo.infrastructure.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** The frozen seed {@code contract/seed/seed-v1.json}, copied to {@code classpath:aforo/seed-v1.json}. */
@Component
public class SeedDataSet {

    /** Location of the seed inside the application. */
    public static final String LOCATION = "aforo/seed-v1.json";

    private final JsonNode root;

    /** Loads the seed. */
    public SeedDataSet() {
        try (InputStream in = new ClassPathResource(LOCATION).getInputStream()) {
            this.root = new ObjectMapper().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + LOCATION, e);
        }
    }

    /** @return the whole document */
    public JsonNode root() {
        return root;
    }

    /** @return {@code version} of the seed */
    public String version() {
        return root.path("version").asText();
    }

    /** @return the documented demo password of every seed user */
    public String password() {
        return root.path("defaults").path("password").asText();
    }

    /**
     * @param name collection name, e.g. {@code users}
     * @return the array
     */
    public JsonNode list(String name) {
        return root.path(name);
    }
}
