package com.cinepulse;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.repository.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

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
                .orShould().dependOnClassesThat().areAssignableTo(Repository.class)
                .allowEmptyShould(true);
        rule.check(classes);
    }

    @Test
    void controllersMustNotExposeOrDependOnJpaEntities() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..controller..")
                .or().areAnnotatedWith(RestController.class)
                .should().dependOnClassesThat().areAnnotatedWith(Entity.class)
                .allowEmptyShould(true);
        rule.check(classes);
    }

    @Test
    void repositoriesMustNotDependOnServicesOrControllers() {
        ArchRule rule = noClasses()
                .that().areAssignableTo(Repository.class)
                .should().dependOnClassesThat().areAnnotatedWith(Service.class)
                .orShould().dependOnClassesThat().areAnnotatedWith(RestController.class)
                .allowEmptyShould(true);
        rule.check(classes);
    }

    @Test
    void roleManagerDataSourceOnlyAccessibleInAdminRoleServiceAndConfig() {
        ArchRule rule = classes()
                .that().resideOutsideOfPackages("com.cinepulse.config..")
                .and().haveSimpleNameNotEndingWith("AdminRoleService")
                .should(notUseRoleManagerBeans())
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

    private static ArchCondition<JavaClass> notUseRoleManagerBeans() {
        return new ArchCondition<>("not reference roleManagerDataSource or roleManagerJdbcTemplate") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                for (JavaMember member : javaClass.getMembers()) {
                    checkQualifierAnnotation(member.tryGetAnnotationOfType(Qualifier.class), javaClass, member.getFullName(), events);
                    if (member instanceof JavaCodeUnit codeUnit) {
                        for (JavaParameter param : codeUnit.getParameters()) {
                            checkQualifierAnnotation(param.tryGetAnnotationOfType(Qualifier.class), javaClass, member.getFullName(), events);
                        }
                    }
                }
                javaClass.getDirectDependenciesFromSelf().forEach(dep -> {
                    if (dep.getTargetClass().getSimpleName().contains("RoleManagerDataSource")) {
                        events.add(SimpleConditionEvent.violated(
                                javaClass,
                                javaClass.getName() + " depends on " + dep.getTargetClass().getName()
                        ));
                    }
                });
            }

            private void checkQualifierAnnotation(
                    Optional<Qualifier> qualifierOpt,
                    JavaClass javaClass,
                    String location,
                    ConditionEvents events
            ) {
                qualifierOpt.ifPresent(qualifier -> {
                    if ("roleManagerDataSource".equals(qualifier.value())
                            || "roleManagerJdbcTemplate".equals(qualifier.value())) {
                        events.add(SimpleConditionEvent.violated(
                                javaClass,
                                location + " must not reference @Qualifier(\"" + qualifier.value() + "\")"
                        ));
                    }
                });
            }
        };
    }
}
