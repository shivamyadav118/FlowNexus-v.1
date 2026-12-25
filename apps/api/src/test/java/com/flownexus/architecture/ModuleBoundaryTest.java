package com.flownexus.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ModuleBoundaryTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.flownexus");

    @Test
    void modulesMustNotAccessOtherModulesInfrastructurePackages() {
        String[] modules = {
                "platform", "identity", "audit", "organization",
                "workflowdefinition", "workflowruntime",
                "sla", "notifications", "attachments", "dashboards", "billing"
        };
        for (String source : modules) {
            for (String target : modules) {
                if (!source.equals(target)) {
                    noClasses()
                            .that().resideInAPackage("com.flownexus.modules." + source + "..")
                            .should().dependOnClassesThat().resideInAPackage("com.flownexus.modules." + target + ".infrastructure..")
                            .check(CLASSES);
                }
            }
        }
    }

    @Test
    void domainLayersMustNotDependOnApiOrWeb() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules..api..",
                        "org.springframework.web.."
                )
                .check(CLASSES);
    }

    @Test
    void sharedkernelMustNotDependOnModulesOrJpaRepositories() {
        noClasses()
                .that().resideInAPackage("com.flownexus.sharedkernel..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules..",
                        "org.springframework.data.jpa.."
                )
                .check(CLASSES);
    }
}
