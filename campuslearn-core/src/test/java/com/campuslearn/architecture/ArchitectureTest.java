package com.campuslearn.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * 模块边界机械守门人（AGENTS.md §3.1）。
 *
 * <p>规则只允许收紧、不允许静默放宽；调整边界需人工审批并登记 decisions.md。
 */
@AnalyzeClasses(packages = "com.campuslearn", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule controllersMustNotDependOnMappers = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..mapper..").allowEmptyShould(true);

    @ArchTest
    static final ArchRule controllersMustNotDependOnEntities = noClasses()
            .that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAPackage("..entity..").allowEmptyShould(true);

    @ArchTest
    static final ArchRule servicesMustNotDependOnControllers = noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAPackage("..controller..").allowEmptyShould(true);

    @ArchTest
    static final ArchRule mappersMayOnlyBeAccessedBySameModuleServices = classes()
            .that().resideInAPackage("..mapper..")
            .should().onlyBeAccessed().byAnyPackage("..service..", "..mapper..", "..config..").allowEmptyShould(true);

    @ArchTest
    static final ArchRule commonMustNotDependOnBusinessModules = noClasses()
            .that().resideInAPackage("com.campuslearn.common..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("com.campuslearn.user..", "com.campuslearn.course..", "com.campuslearn.order..");

    @ArchTest
    static final ArchRule userModuleMustNotTouchOtherModulePersistence = noClasses()
            .that().resideInAPackage("com.campuslearn.user..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.campuslearn.course.mapper..", "com.campuslearn.course.entity..",
                    "com.campuslearn.order.mapper..", "com.campuslearn.order.entity..");

    @ArchTest
    static final ArchRule courseModuleMustNotTouchOtherModulePersistence = noClasses()
            .that().resideInAPackage("com.campuslearn.course..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.campuslearn.user.mapper..", "com.campuslearn.user.entity..",
                    "com.campuslearn.order.mapper..", "com.campuslearn.order.entity..");

    @ArchTest
    static final ArchRule orderModuleMustNotTouchOtherModulePersistence = noClasses()
            .that().resideInAPackage("com.campuslearn.order..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.campuslearn.user.mapper..", "com.campuslearn.user.entity..",
                    "com.campuslearn.course.mapper..", "com.campuslearn.course.entity..");

    /**
     * 学习模块边界（AGENTS §3.1）：learning 只经 CourseQueryApi/OrderAccessApi 读数据，
     * 禁止依赖 course/order/user 的 Mapper/Entity（AC-L-11）。
     */
    @ArchTest
    static final ArchRule learningModuleMustNotTouchOtherModulePersistence = noClasses()
            .that().resideInAPackage("com.campuslearn.learning..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.campuslearn.user.mapper..", "com.campuslearn.user.entity..",
                    "com.campuslearn.course.mapper..", "com.campuslearn.course.entity..",
                    "com.campuslearn.order.mapper..", "com.campuslearn.order.entity..");

    /**
     * 时间契约（Implements.md §1.9，D-M0-08）：对外 DTO/VO 只允许带偏移的时间类型，
     * 禁止 LocalDateTime/Instant 进入接口层，避免 M1 静默输出无偏移时间。
     */
    @ArchTest
    static final ArchRule interfaceModelsMustNotUseLocalDateTime = noClasses()
            .that().resideInAnyPackage("..dto..", "..vo..", "..request..", "..response..")
            .should().dependOnClassesThat().haveFullyQualifiedName("java.time.LocalDateTime")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule interfaceModelsMustNotUseInstant = noClasses()
            .that().resideInAnyPackage("..dto..", "..vo..", "..request..", "..response..")
            .should().dependOnClassesThat().haveFullyQualifiedName("java.time.Instant")
            .allowEmptyShould(true);
}


