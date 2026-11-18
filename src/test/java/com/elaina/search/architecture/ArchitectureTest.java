package com.elaina.search.architecture;
import com.elaina.search.datasource.DataSource;
import com.elaina.search.datasource.TypedDataSource;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

/**
 * 架构守护测试（ArchUnit，编码要求 §8.1）
 * 将编码要求 §1 的分层依赖规则固化为可执行测试，CI 中持续校验：
 *
 * - service 层禁止依赖 datasource 层（防止业务层反向耦合数据源适配层）；
 * - controller 层禁止直接访问 mapper/esdao（必须经 service）；
 * - datasource 包内以 DataSource 结尾的类必须实现 DataSource 接口（适配器统一契约）；
 * - 分层架构规则：controller → service → mapper/esdao 单向依赖。
 *
 *
 * @author elaina
 */
class ArchitectureTest {

    private static JavaClasses importedClasses;

    @BeforeAll
    static void setUp() {
        importedClasses = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.elaina.search");
    }

    @Test
    void service_layer_must_not_depend_on_datasource_layer() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..search.service..")
                .should().dependOnClassesThat().resideInAPackage("..search.datasource..");
        rule.check(importedClasses);
    }

    @Test
    void datasource_layer_must_not_depend_on_web_or_orchestration_layers() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..search.datasource..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..search.controller..", "..search.manager..");
        rule.check(importedClasses);
    }

    @Test
    void controller_layer_must_not_access_data_layer_directly() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("..search.controller..")
                .should().dependOnClassesThat().resideInAnyPackage("..search.mapper..", "..search.esdao..");
        rule.check(importedClasses);
    }

    @Test
    void datasource_adapters_must_implement_unified_interface() {
        // assignableTo：兼容"实现 DataSource"与"实现 TypedDataSource（继承自 DataSource）"两种写法
        ArchRule rule = classes()
                .that().resideInAPackage("..search.datasource..")
                .and().haveSimpleNameEndingWith("DataSource")
                .should().beAssignableTo(com.elaina.search.datasource.DataSource.class);
        rule.check(importedClasses);
    }

    @Test
    void layered_architecture_must_be_respected() {
        // 注意：manager 层（门面）允许访问 datasource 层，故不放入严格分层校验
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("Controller").definedBy("..search.controller..")
                .layer("Service").definedBy("..search.service..")
                .layer("DataAccess").definedBy("..search.mapper..", "..search.esdao..")
                .whereLayer("Controller").mayNotBeAccessedByAnyLayer()
                .whereLayer("Service").mayOnlyBeAccessedByLayers("Controller")
                .whereLayer("DataAccess").mayOnlyBeAccessedByLayers("Service")
                .check(importedClasses);
    }
}
