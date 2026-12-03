package pa.tramites.portal;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

/** Regla de dependencias del plan (3.3): web -> app -> dominio; dominio no conoce capas superiores. */
@AnalyzeClasses(packages = "pa.tramites.portal", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaTest {

    @ArchTest
    static final ArchRule dominioNoDependeDeAppNiWebNiInfra = ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..dominio..")
            .should().dependOnClassesThat().resideInAnyPackage("..app..", "..web..", "..infra..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule appNoDependeDeWeb = ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..app..")
            .should().dependOnClassesThat().resideInAPackage("..web..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule controladoresNoAccedenAInfra = ArchRuleDefinition.noClasses()
            .that().resideInAPackage("..web..")
            .should().dependOnClassesThat().resideInAPackage("..infra..")
            .allowEmptyShould(true);
}
