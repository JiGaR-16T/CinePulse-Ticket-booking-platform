package com.cinepulse;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

class ArchitectureTest {

    private final JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.cinepulse");

    @Test
    void controllersMustNotDependOnRepositories() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..controller..")
                .or().areAnnotatedWith(RestController.class)
                .should().dependOnClassesThat().resideInAPackage("..repository..")
                .allowEmptyShould(true);
        rule.check(classes);
    }

    @Test
    void topLevelModulesMustBeFreeOfCycles() {
        ArchRule rule = slices()
                .matching("com.cinepulse.(*)..")
                .should().beFreeOfCycles()
                .allowEmptyShould(true);
        rule.check(classes);
    }

    @Test
    void configurationClassesMustLiveInConfigPackage() {
        ArchRule rule = classes()
                .that().areAnnotatedWith(Configuration.class)
                .should().resideInAPackage("com.cinepulse.config..")
                .allowEmptyShould(true);
        rule.check(classes);
    }
}
