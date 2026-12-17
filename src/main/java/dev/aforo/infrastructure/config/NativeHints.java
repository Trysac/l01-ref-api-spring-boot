package dev.aforo.infrastructure.config;

import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.util.ClassUtils;

/**
 * Hints for the GraalVM native image (docker phase D3, E020/E021); the JVM build ignores them.
 * Resources: the contract copies under {@code aforo/} and the Flyway migrations of both vendors.
 * Reflection: every record under {@code dev.aforo}, because responses and requests are written and
 * read with Jackson from {@code byte[]} handlers, so Spring AOT cannot see their types.
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints({NativeHints.Resources.class, NativeHints.Records.class})
public class NativeHints {

    /** Registers the resource patterns. */
    static final class Resources implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.resources().registerPattern("aforo/*");
            hints.resources().registerPattern("db/migration/*/*.sql");
        }
    }

    /** Registers Jackson binding hints for every record type in the application (scanned at AOT time). */
    static final class Records implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            var scanner = new ClassPathScanningCandidateComponentProvider(false) {
                @Override
                protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                    return true;
                }
            };
            scanner.addIncludeFilter((reader, factory) ->
                    "java.lang.Record".equals(reader.getClassMetadata().getSuperClassName()));
            var binding = new BindingReflectionHintsRegistrar();
            for (var candidate : scanner.findCandidateComponents("dev.aforo")) {
                binding.registerReflectionHints(hints.reflection(),
                        ClassUtils.resolveClassName(candidate.getBeanClassName(), classLoader));
            }
        }
    }
}
