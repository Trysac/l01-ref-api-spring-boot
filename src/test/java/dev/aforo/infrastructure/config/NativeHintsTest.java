package dev.aforo.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;

class NativeHintsTest {

    @Test
    void registersContractResourcesAndMigrations() {
        RuntimeHints hints = new RuntimeHints();
        new NativeHints.Resources().registerHints(hints, getClass().getClassLoader());
        assertThat(RuntimeHintsPredicates.resource().forResource("aforo/problems.yaml")).accepts(hints);
        assertThat(RuntimeHintsPredicates.resource().forResource("aforo/openapi.yaml")).accepts(hints);
        assertThat(RuntimeHintsPredicates.resource().forResource("aforo/seed-v1.json")).accepts(hints);
        assertThat(RuntimeHintsPredicates.resource().forResource("db/migration/postgresql/V1__init.sql")).accepts(hints);
    }

    @Test
    void registersResponseRecordsForBinding() {
        RuntimeHints hints = new RuntimeHints();
        new NativeHints.Records().registerHints(hints, getClass().getClassLoader());
        assertThat(RuntimeHintsPredicates.reflection().onType(dev.aforo.application.view.Views.TokenPair.class))
                .accepts(hints);
        assertThat(RuntimeHintsPredicates.reflection().onMethodInvocation(
                dev.aforo.application.view.Views.TokenPair.class, "accessToken")).accepts(hints);
    }
}
