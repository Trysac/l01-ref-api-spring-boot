package dev.aforo;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Layer rules of the sheet (§6): domain without frameworks, web without JPA, application without web. */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("dev.aforo");
    }

    @Test
    void domainDependsOnlyOnTheJdk() {
        classes().that().resideInAPackage("dev.aforo.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "dev.aforo.domain..")
                .check(classes);
    }

    @Test
    void webDoesNotTouchPersistence() {
        noClasses().that().resideInAPackage("dev.aforo.web..")
                .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..",
                        "org.springframework.data..", "dev.aforo.application.model..", "org.hibernate..")
                .check(classes);
        noClasses().that().resideInAPackage("dev.aforo.web..")
                .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .check(classes);
    }

    @Test
    void webTalksToApplicationOnlyNotToInfrastructure() {
        noClasses().that().resideInAPackage("dev.aforo.web..")
                .should().dependOnClassesThat().resideInAPackage("dev.aforo.infrastructure..")
                .check(classes);
    }

    @Test
    void applicationDoesNotDependOnWebOrInfrastructure() {
        noClasses().that().resideInAPackage("dev.aforo.application..")
                .should().dependOnClassesThat().resideInAnyPackage("dev.aforo.web..", "dev.aforo.infrastructure..",
                        "jakarta.servlet..", "org.springframework.web..", "org.springframework.http..")
                .check(classes);
    }

    @Test
    void infrastructureDoesNotDependOnWeb() {
        noClasses().that().resideInAPackage("dev.aforo.infrastructure..")
                .should().dependOnClassesThat().resideInAPackage("dev.aforo.web..")
                .check(classes);
    }
}
