package org.ikigaidigital;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Hexagonal dependency rules. The domain is the root package itself ({@code TimeDeposit} and
 * {@code TimeDepositCalculator} must stay there) plus {@code interest}. Layers that have no classes yet
 * are optional, so each rule starts checking as soon as the layer appears.
 */
@AnalyzeClasses(packages = "org.ikigaidigital", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    // Without a trailing ".." the root package matches exactly, excluding its subpackages.
    private static final String DOMAIN_ROOT = "org.ikigaidigital";
    private static final String DOMAIN_INTEREST = "org.ikigaidigital.interest..";
    private static final String APPLICATION = "org.ikigaidigital.application..";
    private static final String REST_ADAPTER = "org.ikigaidigital.adapter.in.rest..";
    private static final String PERSISTENCE_ADAPTER = "org.ikigaidigital.adapter.out.persistence..";
    private static final String BOOTSTRAP = "org.ikigaidigital.bootstrap..";

    @ArchTest
    static final ArchRule layersPointInward = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Domain").definedBy(DOMAIN_ROOT, DOMAIN_INTEREST)
            .optionalLayer("Application").definedBy(APPLICATION)
            .optionalLayer("RestAdapter").definedBy(REST_ADAPTER)
            .optionalLayer("PersistenceAdapter").definedBy(PERSISTENCE_ADAPTER)
            .layer("Bootstrap").definedBy(BOOTSTRAP)
            .whereLayer("RestAdapter").mayOnlyBeAccessedByLayers("Bootstrap")
            .whereLayer("PersistenceAdapter").mayOnlyBeAccessedByLayers("Bootstrap")
            .whereLayer("Application").mayOnlyBeAccessedByLayers("RestAdapter", "PersistenceAdapter", "Bootstrap")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "RestAdapter", "PersistenceAdapter", "Bootstrap")
            .whereLayer("Bootstrap").mayNotBeAccessedByAnyLayer()
            .ensureAllClassesAreContainedInArchitecture();

    @ArchTest
    static final ArchRule domainIsFrameworkFree = classes()
            .that().resideInAnyPackage(DOMAIN_ROOT, DOMAIN_INTEREST)
            .should().onlyDependOnClassesThat().resideInAnyPackage(DOMAIN_ROOT, DOMAIN_INTEREST, "java..");

    // An allow-list like the domain rule: a deny-list of frameworks would miss any library it does not name.
    @ArchTest
    static final ArchRule applicationIsFrameworkFree = classes()
            .that().resideInAPackage(APPLICATION)
            .should().onlyDependOnClassesThat().resideInAnyPackage(DOMAIN_ROOT, DOMAIN_INTEREST, APPLICATION, "java..")
            .allowEmptyShould(true);

    // Interest policies get an InterestContext instead of TimeDeposit, which keeps this package independent.
    @ArchTest
    static final ArchRule interestPoliciesDoNotDependOnDomainRoot = noClasses()
            .that().resideInAPackage(DOMAIN_INTEREST)
            .should().dependOnClassesThat().resideInAPackage(DOMAIN_ROOT);

    @ArchTest
    static final ArchRule noPackageCycles = slices()
            .matching("org.ikigaidigital.(**)")
            .should().beFreeOfCycles();
}
