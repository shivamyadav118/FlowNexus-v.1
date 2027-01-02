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

    @Test
    void sharedkernelMustNotContainDomainSpecificEvents_Cr08() {
        noClasses()
                .that().resideInAPackage("com.flownexus.sharedkernel..")
                .should().haveSimpleNameEndingWith("OutcomeEvent")
                .orShould().haveSimpleNameEndingWith("OrderEvent")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void workflowruntimeMustNotDependOnManufacturingOrDashboards() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.workflowruntime..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.manufacturing..",
                        "com.flownexus.modules.dashboards.infrastructure.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void documentIntelligenceAndAiConfiguratorRespectModuleBoundaries_Cr10() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.documentintelligence..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.organization..",
                        "com.flownexus.modules.workflowdefinition..",
                        "com.flownexus.modules.workflowruntime..",
                        "com.flownexus.modules.dashboards..",
                        "com.flownexus.modules.manufacturing.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAPackage("com.flownexus.modules.aiconfigurator..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.dashboards..",
                        "com.flownexus.modules.dashboardengine..",
                        "com.flownexus.modules.workflowruntime..",
                        "com.flownexus.modules.manufacturing.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void dashboardEngineMustHaveZeroConcreteBusinessDependencies_Cr09() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.dashboardengine..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.organization..",
                        "com.flownexus.modules.workflowdefinition..",
                        "com.flownexus.modules.workflowruntime..",
                        "com.flownexus.modules.sla..",
                        "com.flownexus.modules.manufacturing..",
                        "com.flownexus.modules.aiconfigurator.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void manufacturingMustRespectModuleBoundaries_Cr09() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.manufacturing..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.dashboardengine.api..",
                        "com.flownexus.modules.dashboardengine.application..",
                        "com.flownexus.modules.dashboardengine.domain..",
                        "com.flownexus.modules.dashboardengine.infrastructure..",
                        "com.flownexus.modules.dashboards..",
                        "com.flownexus.modules.aiconfigurator..",
                        "com.flownexus.modules.documentintelligence..",
                        "com.flownexus.modules.reportingexport.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void reportingExportMustRespectModuleBoundaries_P5() {
        String[] otherModules = {
                "platform", "identity", "audit", "organization",
                "workflowdefinition", "workflowruntime", "sla",
                "notifications", "attachments", "dashboards", "dashboardengine",
                "billing", "manufacturing", "aiconfigurator", "documentintelligence"
        };
        for (String target : otherModules) {
            noClasses()
                    .that().resideInAPackage("com.flownexus.modules.reportingexport..")
                    .should().dependOnClassesThat().resideInAPackage("com.flownexus.modules." + target + ".infrastructure..")
                    .allowEmptyShould(true)
                    .check(CLASSES);
        }
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.reportingexport..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.aiconfigurator..",
                        "com.flownexus.modules.documentintelligence.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAnyPackage(
                        "com.flownexus.modules.organization..",
                        "com.flownexus.modules.workflowdefinition..",
                        "com.flownexus.modules.workflowruntime..",
                        "com.flownexus.modules.sla..",
                        "com.flownexus.modules.dashboardengine.."
                )
                .should().dependOnClassesThat().resideInAPackage("com.flownexus.modules.reportingexport..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void sharedkernelOperationsMustRemainFrameworkIndependent_R1() {
        noClasses()
                .that().resideInAPackage("com.flownexus.sharedkernel.operations..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta..",
                        "com.fasterxml.jackson..",
                        "com.flownexus.modules.."
                )
                .check(CLASSES);
    }

    @Test
    void businessOperationRegistryMustRespectModuleBoundaries_R2() {
        noClasses()
                .that().resideInAPackage("com.flownexus.modules.operationregistry..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.manufacturing..",
                        "com.flownexus.modules.aiconfigurator..",
                        "com.flownexus.modules.documentintelligence..",
                        "com.flownexus.modules.reportingexport..",
                        "com.flownexus.modules.platform.infrastructure..",
                        "com.flownexus.modules.identity.infrastructure..",
                        "com.flownexus.modules.organization.infrastructure..",
                        "com.flownexus.modules.workflowdefinition.infrastructure..",
                        "com.flownexus.modules.workflowruntime.infrastructure..",
                        "com.flownexus.modules.sla.infrastructure..",
                        "com.flownexus.modules.notifications.infrastructure..",
                        "com.flownexus.modules.attachments.infrastructure..",
                        "com.flownexus.modules.dashboards.infrastructure..",
                        "com.flownexus.modules.dashboardengine.infrastructure..",
                        "com.flownexus.modules.billing.infrastructure.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAnyPackage(
                        "com.flownexus.modules.aiconfigurator..",
                        "com.flownexus.modules.documentintelligence..",
                        "com.flownexus.modules.manufacturing.."
                )
                .should().dependOnClassesThat().resideInAPackage("com.flownexus.modules.operationregistry..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    void workflowModulesMustInvokeOperationsViaSharedKernelPort_R5() {
        noClasses()
                .that().resideInAnyPackage(
                        "com.flownexus.modules.workflowruntime..",
                        "com.flownexus.modules.workflowdefinition.."
                )
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.flownexus.modules.operationregistry..",
                        "com.flownexus.modules.manufacturing.."
                )
                .allowEmptyShould(true)
                .check(CLASSES);

        noClasses()
                .that().resideInAPackage("com.flownexus.modules.operationregistry..")
                .should().dependOnClassesThat().resideInAPackage("com.flownexus.modules.workflowruntime..")
                .allowEmptyShould(true)
                .check(CLASSES);
    }
}
