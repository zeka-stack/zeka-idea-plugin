package dev.dong4j.zeka.stack.idea.javadoc.task;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.codeStyle.CodeStyleManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

import dev.dong4j.zeka.stack.idea.javadoc.settings.SettingsState;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * TaskCollector 代码优化功能测试类
 * <p>
 * 验证类代码优化规则，以及任务提取源码时的注释清理和压缩开关。
 *
 * @author dong4j
 * @version 1.0.0
 * @date 2025.10.24
 * @since 1.0.0
 */
@DisplayName("TaskCollector 代码优化功能测试")
class TaskCollectorCodeOptimizationTest {
    /** 模拟项目，用于提供代码格式化服务 */
    private Project mockProject;
    /** 收集器使用的实际设置对象 */
    private SettingsState settings;
    /** 任务收集器，用于收集和管理任务信息 */
    private TaskCollector taskCollector;

    /**
     * 构造时将应用级设置替换为当前用例的设置，避免依赖 IntelliJ 应用容器。
     */
    @BeforeEach
    void setUp() {
        settings = new SettingsState();
        mockProject = mock(Project.class);
        try (MockedStatic<SettingsState> mockedSettings = mockStatic(SettingsState.class)) {
            mockedSettings.when(SettingsState::getInstance).thenReturn(settings);
            taskCollector = new TaskCollector(mockProject);
        }
    }

    /**
     * 测试代码优化功能 - 删除空行
     * <p>
     * 测试场景：对包含多余空行的 Java 类代码进行优化处理
     * 预期结果：优化后的代码应去除所有空行，保留原有逻辑结构
     */
    @Test
    @DisplayName("测试代码优化功能 - 删除空行")
    void testOptimizeClassCode_removeEmptyLines() {
        // 使用反射访问私有方法进行测试
        String originalCode = """
            public class TestClass {

                private String name;

                public String getName() {
                    return name;
                }

            }
            """;

        String optimized = invokeOptimizeClassCode(originalCode);

        // 验证空行被删除
        assertThat(optimized).doesNotContain("\n\n");
        assertThat(optimized).contains("public class TestClass {");
        assertThat(optimized).contains("private String name;");
        assertThat(optimized).contains("public String getName() {");
    }

    /**
     * 测试代码优化功能 - 删除单行注释
     * <p>
     * 启用压缩后，源码提取会先优化类代码，再由 Core 预处理删除行尾注释。
     * 验证整行和行尾注释都被删除，类定义、字段和方法体得以保留。
     */
    @Test
    @DisplayName("测试代码优化功能 - 删除单行注释")
    void testOptimizeClassCode_removeSingleLineComments() {
        settings.enableCodeCompression = true;

        String originalCode = """
            public class TestClass {
                // 这是一个测试类
                private String name;

                // 获取名称的方法
                public String getName() {
                    return name; // 返回名称
                }
            }
            """;

        String optimized = invokeGetCodeWithComment(originalCode);

        assertThat(optimized)
            .doesNotContain("// 这是一个测试类", "// 获取名称的方法", "// 返回名称")
            .contains("public class TestClass{", "private String name;", "public String getName(){", "return name;");
    }

    /**
     * 测试代码优化功能中的 Javadoc 注释保留逻辑
     * <p>
     * 测试场景：验证优化代码时是否能够正确保留原有的 Javadoc 注释
     * 预期结果：优化后的代码应包含原始的 Javadoc 注释内容，包括类注释和方法注释
     * <p>
     * 特殊说明：测试数据中包含一个带有 Javadoc 注释的测试类，优化过程应确保注释内容完整保留
     */
    @Test
    @DisplayName("测试代码优化功能 - 保留 Javadoc 注释")
    void testOptimizeClassCode_preserveJavaDocComments() {
        String originalCode = """
            /**
             * 测试类
             * <p>这是一个用于测试的类
             */
            public class TestClass {
                /**
                 * 获取名称
                 * @return 名称
                 */
                public String getName() {
                    return name;
                }
            }
            """;

        String optimized = invokeOptimizeClassCode(originalCode);

        // 验证 Javadoc 注释被保留
        assertThat(optimized).contains("/**");
        assertThat(optimized).contains("测试类");
        assertThat(optimized).contains("获取名称");
        assertThat(optimized).contains("@return 名称");

        // 验证代码保留
        assertThat(optimized).contains("public class TestClass {");
        assertThat(optimized).contains("public String getName() {");
    }

    /**
     * 测试代码优化功能中的行数截取逻辑
     * <p>
     * 测试场景：当设置的最大行数小于实际代码行数时
     * 预期结果：优化后的代码应保留前几行，并在末尾添加截取提示信息
     * <p>
     * 特殊说明：测试中设置 settings.maxClassCodeLines 为 5，原代码有 6 行，预期截取后仅保留前 5 行，并提示“// ... (代码已截取，超过 5 行)”
     */
    @Test
    @DisplayName("测试代码优化功能 - 行数截取")
    void testOptimizeClassCode_lineTruncation() {
        // 设置较小的最大行数进行测试
        settings.maxClassCodeLines = 5;

        String originalCode = """
            public class TestClass {
                private String field1;
                private String field2;
                private String field3;
                private String field4;
                private String field5;
                private String field6;
            }
            """;

        String optimized = invokeOptimizeClassCode(originalCode);

        // 验证代码被截取
        assertThat(optimized).contains("// ... (代码已截取，超过 5 行)");
        assertThat(optimized).contains("public class TestClass {");
        assertThat(optimized).contains("private String field1;");

        // 验证后面的字段被截取
        assertThat(optimized).doesNotContain("private String field6;");
    }

    /**
     * 测试代码优化功能 - 禁用优化场景
     * <p>
     * 测试目标：验证当禁用代码优化时，优化方法不会对原始代码进行任何修改
     * 测试场景：设置 enableCodeCompression 为 false，从包含空行和注释的 PSI 元素提取源码
     * 预期结果：提取的代码应与原始代码完全一致
     */
    @Test
    @DisplayName("测试代码优化功能 - 禁用优化")
    void testOptimizeClassCode_disabled() {
        settings.enableCodeCompression = false;

        String originalCode = """
            public class TestClass {

                // 这是一个注释
                private String name;

            }
            """;

        String optimized = invokeGetCodeWithComment(originalCode);

        assertThat(optimized).isEqualTo(originalCode);
    }

    /**
     * 测试代码优化功能 - 空代码处理
     * <p>
     * 测试场景：输入为空字符串时
     * 预期结果：应返回原始空字符串
     * <p>
     * 该测试验证当传入空代码时，优化方法能够正确返回原始值，确保空值处理逻辑正常
     */
    @Test
    @DisplayName("测试代码优化功能 - 空代码处理")
    void testOptimizeClassCode_emptyCode() {
        String originalCode = "";
        String optimized = invokeOptimizeClassCode(originalCode);

        // 验证空代码返回原始值
        assertThat(optimized).isEqualTo(originalCode);
    }

    /**
     * 验证类代码优化方法的 @NotNull 参数检查会拒绝 null。
     */
    @Test
    @DisplayName("测试代码优化功能 - 拒绝 null 输入")
    void testOptimizeClassCode_nullCode() {
        assertThatThrownBy(() -> invokeOptimizeClassCode(null))
            .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    /** 直接验证类代码优化规则，包括 Core 预处理前的截取提示。 */
    private String invokeOptimizeClassCode(String originalCode) {
        return invokeCodeMethod("optimizeClassCode", String.class, originalCode);
    }

    /** 用原样返回 PSI 副本的格式化服务，隔离 IDE 格式化对源码提取断言的影响。 */
    private String invokeGetCodeWithComment(String originalCode) {
        PsiClass element = mock(PsiClass.class);
        PsiElement copy = mock(PsiElement.class);
        when(element.getText()).thenReturn(originalCode);
        when(element.copy()).thenReturn(copy);
        when(copy.getText()).thenReturn(originalCode);

        CodeStyleManager codeStyleManager = mock(CodeStyleManager.class);
        when(mockProject.getService(CodeStyleManager.class)).thenReturn(codeStyleManager);
        when(codeStyleManager.reformat(copy)).thenReturn(copy);

        return invokeCodeMethod("getCodeWithComment", PsiElement.class, element);
    }

    /** 通过生产方法的实际签名调用代码处理逻辑，并保留被调用方法抛出的异常。 */
    private String invokeCodeMethod(String methodName, Class<?> parameterType, Object argument) {
        try {
            Method method = TaskCollector.class.getDeclaredMethod(methodName, parameterType);
            method.setAccessible(true);
            return (String) method.invoke(taskCollector, argument);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法调用 " + methodName + " 方法", e);
        }
    }
}
