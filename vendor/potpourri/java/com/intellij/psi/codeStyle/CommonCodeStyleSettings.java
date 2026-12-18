package com.intellij.psi.codeStyle;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jdom.Element;

public class CommonCodeStyleSettings {
    // Field declarations shared by the IntelliJ IDEA and WebStorm SDKs.
    public int RIGHT_MARGIN = -1;
    public boolean LINE_COMMENT_AT_FIRST_COLUMN = true;
    public boolean BLOCK_COMMENT_AT_FIRST_COLUMN = true;
    public boolean LINE_COMMENT_ADD_SPACE = false;
    public boolean BLOCK_COMMENT_ADD_SPACE = false;
    public boolean LINE_COMMENT_ADD_SPACE_ON_REFORMAT = false;
    public boolean LINE_COMMENT_ADD_SPACE_IN_SUPPRESSION = false;
    public boolean KEEP_LINE_BREAKS = true;
    public boolean KEEP_FIRST_COLUMN_COMMENT = true;
    public boolean KEEP_CONTROL_STATEMENT_IN_ONE_LINE = true;
    public int KEEP_BLANK_LINES_IN_DECLARATIONS = 2;
    public int KEEP_BLANK_LINES_IN_CODE = 2;
    public int KEEP_BLANK_LINES_BETWEEN_PACKAGE_DECLARATION_AND_HEADER = 2;
    public int KEEP_BLANK_LINES_BEFORE_RBRACE = 2;
    public int BLANK_LINES_BEFORE_PACKAGE = 0;
    public int BLANK_LINES_AFTER_PACKAGE = 1;
    public int BLANK_LINES_BEFORE_IMPORTS = 1;
    public int BLANK_LINES_AFTER_IMPORTS = 1;
    public int BLANK_LINES_AROUND_CLASS = 1;
    public int BLANK_LINES_AROUND_FIELD = 0;
    public int BLANK_LINES_AROUND_METHOD = 1;
    public int BLANK_LINES_BEFORE_METHOD_BODY = 0;
    public int BLANK_LINES_AROUND_FIELD_IN_INTERFACE = 0;
    public int BLANK_LINES_AROUND_METHOD_IN_INTERFACE = 1;
    public int BLANK_LINES_AFTER_CLASS_HEADER = 0;
    public int BLANK_LINES_AFTER_ANONYMOUS_CLASS_HEADER = 0;
    public int BLANK_LINES_BEFORE_CLASS_END = 0;
    public static final int END_OF_LINE = 1;
    public static final int NEXT_LINE = 2;
    public static final int NEXT_LINE_SHIFTED = 3;
    public static final int NEXT_LINE_SHIFTED2 = 4;
    public static final int NEXT_LINE_IF_WRAPPED = 5;
    public int BRACE_STYLE = 1;
    public int CLASS_BRACE_STYLE = 1;
    public int METHOD_BRACE_STYLE = 1;
    public int LAMBDA_BRACE_STYLE = 1;
    public boolean DO_NOT_INDENT_TOP_LEVEL_CLASS_MEMBERS = false;
    public boolean ELSE_ON_NEW_LINE = false;
    public boolean WHILE_ON_NEW_LINE = false;
    public boolean CATCH_ON_NEW_LINE = false;
    public boolean FINALLY_ON_NEW_LINE = false;
    public boolean INDENT_CASE_FROM_SWITCH = true;
    public boolean CASE_STATEMENT_ON_NEW_LINE = true;
    public boolean INDENT_BREAK_FROM_CASE = true;
    public boolean SPECIAL_ELSE_IF_TREATMENT = true;
    public boolean ALIGN_MULTILINE_CHAINED_METHODS = false;
    public boolean ALIGN_MULTILINE_PARAMETERS = true;
    public boolean ALIGN_MULTILINE_PARAMETERS_IN_CALLS = false;
    public boolean ALIGN_MULTILINE_RESOURCES = true;
    public boolean ALIGN_MULTILINE_FOR = true;
    public boolean ALIGN_MULTILINE_BINARY_OPERATION = false;
    public boolean ALIGN_MULTILINE_ASSIGNMENT = false;
    public boolean ALIGN_MULTILINE_TERNARY_OPERATION = false;
    public boolean ALIGN_MULTILINE_THROWS_LIST = false;
    public boolean ALIGN_THROWS_KEYWORD = false;
    public boolean ALIGN_MULTILINE_EXTENDS_LIST = false;
    public boolean ALIGN_MULTILINE_METHOD_BRACKETS = false;
    public boolean ALIGN_MULTILINE_PARENTHESIZED_EXPRESSION = false;
    public boolean ALIGN_MULTILINE_ARRAY_INITIALIZER_EXPRESSION = false;
    public boolean ALIGN_GROUP_FIELD_DECLARATIONS = false;
    public boolean ALIGN_CONSECUTIVE_VARIABLE_DECLARATIONS = false;
    public boolean ALIGN_CONSECUTIVE_ASSIGNMENTS = false;
    public boolean ALIGN_SUBSEQUENT_SIMPLE_METHODS = false;
    public boolean SPACE_AROUND_ASSIGNMENT_OPERATORS = true;
    public boolean SPACE_AROUND_LOGICAL_OPERATORS = true;
    public boolean SPACE_AROUND_EQUALITY_OPERATORS = true;
    public boolean SPACE_AROUND_RELATIONAL_OPERATORS = true;
    public boolean SPACE_AROUND_BITWISE_OPERATORS = true;
    public boolean SPACE_AROUND_ADDITIVE_OPERATORS = true;
    public boolean SPACE_AROUND_MULTIPLICATIVE_OPERATORS = true;
    public boolean SPACE_AROUND_SHIFT_OPERATORS = true;
    public boolean SPACE_AROUND_UNARY_OPERATOR = false;
    public boolean SPACE_AROUND_LAMBDA_ARROW = true;
    public boolean SPACE_AROUND_METHOD_REF_DBL_COLON = false;
    public boolean SPACE_AFTER_COMMA = true;
    public boolean SPACE_AFTER_COMMA_IN_TYPE_ARGUMENTS = true;
    public boolean SPACE_BEFORE_COMMA = false;
    public boolean SPACE_AFTER_SEMICOLON = true;
    public boolean SPACE_BEFORE_SEMICOLON = false;
    public boolean SPACE_WITHIN_PARENTHESES = false;
    public boolean SPACE_WITHIN_METHOD_CALL_PARENTHESES = false;
    public boolean SPACE_WITHIN_EMPTY_METHOD_CALL_PARENTHESES = false;
    public boolean SPACE_WITHIN_METHOD_PARENTHESES = false;
    public boolean SPACE_WITHIN_EMPTY_METHOD_PARENTHESES = false;
    public boolean SPACE_WITHIN_IF_PARENTHESES = false;
    public boolean SPACE_WITHIN_WHILE_PARENTHESES = false;
    public boolean SPACE_WITHIN_FOR_PARENTHESES = false;
    public boolean SPACE_WITHIN_TRY_PARENTHESES = false;
    public boolean SPACE_WITHIN_CATCH_PARENTHESES = false;
    public boolean SPACE_WITHIN_SWITCH_PARENTHESES = false;
    public boolean SPACE_WITHIN_SYNCHRONIZED_PARENTHESES = false;
    public boolean SPACE_WITHIN_CAST_PARENTHESES = false;
    public boolean SPACE_WITHIN_BRACKETS = false;
    public boolean SPACE_WITHIN_BRACES = false;
    public boolean SPACE_WITHIN_ARRAY_INITIALIZER_BRACES = false;
    public boolean SPACE_WITHIN_EMPTY_ARRAY_INITIALIZER_BRACES = false;
    public boolean SPACE_AFTER_TYPE_CAST = true;
    public boolean SPACE_BEFORE_METHOD_CALL_PARENTHESES = false;
    public boolean SPACE_BEFORE_METHOD_PARENTHESES = false;
    public boolean SPACE_BEFORE_IF_PARENTHESES = true;
    public boolean SPACE_BEFORE_WHILE_PARENTHESES = true;
    public boolean SPACE_BEFORE_FOR_PARENTHESES = true;
    public boolean SPACE_BEFORE_TRY_PARENTHESES = true;
    public boolean SPACE_BEFORE_CATCH_PARENTHESES = true;
    public boolean SPACE_BEFORE_SWITCH_PARENTHESES = true;
    public boolean SPACE_BEFORE_SYNCHRONIZED_PARENTHESES = true;
    public boolean SPACE_BEFORE_CLASS_LBRACE = true;
    public boolean SPACE_BEFORE_METHOD_LBRACE = true;
    public boolean SPACE_BEFORE_IF_LBRACE = true;
    public boolean SPACE_BEFORE_ELSE_LBRACE = true;
    public boolean SPACE_BEFORE_WHILE_LBRACE = true;
    public boolean SPACE_BEFORE_FOR_LBRACE = true;
    public boolean SPACE_BEFORE_DO_LBRACE = true;
    public boolean SPACE_BEFORE_SWITCH_LBRACE = true;
    public boolean SPACE_BEFORE_TRY_LBRACE = true;
    public boolean SPACE_BEFORE_CATCH_LBRACE = true;
    public boolean SPACE_BEFORE_FINALLY_LBRACE = true;
    public boolean SPACE_BEFORE_SYNCHRONIZED_LBRACE = true;
    public boolean SPACE_BEFORE_ARRAY_INITIALIZER_LBRACE = false;
    public boolean SPACE_BEFORE_ANNOTATION_ARRAY_INITIALIZER_LBRACE = false;
    public boolean SPACE_BEFORE_ELSE_KEYWORD = true;
    public boolean SPACE_BEFORE_WHILE_KEYWORD = true;
    public boolean SPACE_BEFORE_CATCH_KEYWORD = true;
    public boolean SPACE_BEFORE_FINALLY_KEYWORD = true;
    public boolean SPACE_BEFORE_QUEST = true;
    public boolean SPACE_AFTER_QUEST = true;
    public boolean SPACE_BEFORE_COLON = true;
    public boolean SPACE_AFTER_COLON = true;
    public boolean SPACE_BEFORE_TYPE_PARAMETER_LIST = false;
    public static final int DO_NOT_WRAP = 0;
    public static final int WRAP_AS_NEEDED = 1;
    public static final int WRAP_ALWAYS = 2;
    public static final int WRAP_ON_EVERY_ITEM = 4;
    public int CALL_PARAMETERS_WRAP = 0;
    public boolean PREFER_PARAMETERS_WRAP = false;
    public boolean CALL_PARAMETERS_LPAREN_ON_NEXT_LINE = false;
    public boolean CALL_PARAMETERS_RPAREN_ON_NEXT_LINE = false;
    public int METHOD_PARAMETERS_WRAP = 0;
    public boolean METHOD_PARAMETERS_LPAREN_ON_NEXT_LINE = false;
    public boolean METHOD_PARAMETERS_RPAREN_ON_NEXT_LINE = false;
    public int RESOURCE_LIST_WRAP = 0;
    public boolean RESOURCE_LIST_LPAREN_ON_NEXT_LINE = false;
    public boolean RESOURCE_LIST_RPAREN_ON_NEXT_LINE = false;
    public int EXTENDS_LIST_WRAP = 0;
    public int THROWS_LIST_WRAP = 0;
    public int EXTENDS_KEYWORD_WRAP = 0;
    public int THROWS_KEYWORD_WRAP = 0;
    public int METHOD_CALL_CHAIN_WRAP = 0;
    public boolean WRAP_FIRST_METHOD_IN_CALL_CHAIN = false;
    public boolean PARENTHESES_EXPRESSION_LPAREN_WRAP = false;
    public boolean PARENTHESES_EXPRESSION_RPAREN_WRAP = false;
    public int BINARY_OPERATION_WRAP = 0;
    public boolean BINARY_OPERATION_SIGN_ON_NEXT_LINE = false;
    public int TERNARY_OPERATION_WRAP = 0;
    public boolean TERNARY_OPERATION_SIGNS_ON_NEXT_LINE = false;
    public boolean MODIFIER_LIST_WRAP = false;
    public boolean KEEP_SIMPLE_BLOCKS_IN_ONE_LINE = false;
    public boolean KEEP_SIMPLE_METHODS_IN_ONE_LINE = false;
    public boolean KEEP_SIMPLE_LAMBDAS_IN_ONE_LINE = false;
    public boolean KEEP_SIMPLE_CLASSES_IN_ONE_LINE = false;
    public boolean KEEP_MULTIPLE_EXPRESSIONS_IN_ONE_LINE = false;
    public int FOR_STATEMENT_WRAP = 0;
    public boolean FOR_STATEMENT_LPAREN_ON_NEXT_LINE = false;
    public boolean FOR_STATEMENT_RPAREN_ON_NEXT_LINE = false;
    public int ARRAY_INITIALIZER_WRAP = 0;
    public boolean ARRAY_INITIALIZER_LBRACE_ON_NEXT_LINE = false;
    public boolean ARRAY_INITIALIZER_RBRACE_ON_NEXT_LINE = false;
    public int ASSIGNMENT_WRAP = 0;
    public boolean PLACE_ASSIGNMENT_SIGN_ON_NEXT_LINE = false;
    public boolean WRAP_COMMENTS = false;
    public int ASSERT_STATEMENT_WRAP = 0;
    public int SWITCH_EXPRESSIONS_WRAP = 1;
    public boolean ASSERT_STATEMENT_COLON_ON_NEXT_LINE = false;
    public static final int DO_NOT_FORCE = 0;
    public static final int FORCE_BRACES_IF_MULTILINE = 1;
    public static final int FORCE_BRACES_ALWAYS = 3;
    public int IF_BRACE_FORCE = 0;
    public int DOWHILE_BRACE_FORCE = 0;
    public int WHILE_BRACE_FORCE = 0;
    public int FOR_BRACE_FORCE = 0;
    public boolean WRAP_LONG_LINES = false;
    public int METHOD_ANNOTATION_WRAP = 2;
    public int CLASS_ANNOTATION_WRAP = 2;
    public int FIELD_ANNOTATION_WRAP = 2;
    public int PARAMETER_ANNOTATION_WRAP = 0;
    public int VARIABLE_ANNOTATION_WRAP = 0;
    public boolean SPACE_BEFORE_ANOTATION_PARAMETER_LIST = false;
    public boolean SPACE_WITHIN_ANNOTATION_PARENTHESES = false;
    public int ENUM_CONSTANTS_WRAP = 0;
    public String BUILDER_METHODS = "";
    public boolean KEEP_BUILDER_METHODS_INDENTS = false;
    public static final int REARRANGE_ACCORDIND_TO_DIALOG = 0;
    public static final int REARRANGE_ALWAYS = 1;
    public static final int REARRANGE_NEVER = 2;
    public int FORCE_REARRANGE_MODE = 0;

    public int WRAP_ON_TYPING = WrapOnTyping.DEFAULT.intValue;

    public enum WrapOnTyping {
        DEFAULT(-1), NO_WRAP(0), WRAP(1);

        public int intValue;

        WrapOnTyping(int intValue) { this.intValue = intValue; }
    }

    private final Language language;
    private CodeStyleSettings rootSettings;
    private IndentOptions indentOptions;
    private List<Integer> softMargins = List.of();
    private boolean forceArrangeMenuAvailable;

    public CommonCodeStyleSettings(Language language) { this.language = Objects.requireNonNull(language); }
    public Language getLanguage() { return language; }

    void setRootSettings(CodeStyleSettings settings) { rootSettings = Objects.requireNonNull(settings); }
    public CodeStyleSettings getRootSettings() { return Objects.requireNonNull(rootSettings, "No root code style settings"); }
    public IndentOptions initIndentOptions() { return indentOptions = new IndentOptions(); }
    public IndentOptions getIndentOptions() { return indentOptions; }
    public boolean isLineCommentInTheFirstColumn() { return LINE_COMMENT_AT_FIRST_COLUMN; }
    public boolean isLineCommentFollowedWithSpace() { return LINE_COMMENT_ADD_SPACE; }
    public boolean isBlockCommentIncludesSpace() { return BLOCK_COMMENT_ADD_SPACE; }
    public boolean isForceArrangeMenuAvailable() { return forceArrangeMenuAvailable; }
    public void setForceArrangeMenuAvailable(boolean available) { forceArrangeMenuAvailable = available; }
    public List<Integer> getSoftMargins() { return softMargins; }
    public void setSoftMargins(List<Integer> margins) { softMargins = List.copyOf(margins); }

    public boolean isBuilderMethod(String name) {
        return Arrays.stream(BUILDER_METHODS.split(",")).map(String::trim).filter(method -> !method.isEmpty()).anyMatch(name::equals);
    }

    protected static void copyPublicFields(Object from, Object to) { CodeStyleFields.copy(from, to); }

    public void copyFrom(CommonCodeStyleSettings source) {
        copyPublicFields(source, this);
        indentOptions = source.indentOptions == null ? null : source.indentOptions.copy();
        softMargins = source.softMargins;
        forceArrangeMenuAvailable = source.forceArrangeMenuAvailable;
    }

    public CommonCodeStyleSettings clone(CodeStyleSettings root) {
        var copy = new CommonCodeStyleSettings(language);
        copy.setRootSettings(root);
        copy.copyFrom(this);
        return copy;
    }

    public void readExternal(Element element) {
        CodeStyleFields.read(element, this);
        var indent = element.getChild("indentOptions");
        if (indent != null) {
            if (indentOptions == null) initIndentOptions();
            indentOptions.readExternal(indent);
        }
        softMargins = CodeStyleFields.readMargins(element, softMargins);
    }

    public void writeExternal(Element element) { writeExternal(element, null); }

    public void writeExternal(Element element, LanguageCodeStyleProvider provider) {
        var defaults = provider == null ? new CommonCodeStyleSettings(language) : provider.getDefaultCommonSettings();
        if (defaults == null) defaults = new CommonCodeStyleSettings(language);
        CodeStyleFields.write(element, this, defaults);
        if (indentOptions != null) {
            var indent = new Element("indentOptions");
            var defaultIndent = defaults.getIndentOptions();
            indentOptions.serialize(indent, defaultIndent != null ? defaultIndent : IndentOptions.DEFAULT_INDENT_OPTIONS);
            if (!indent.getChildren().isEmpty()) element.addContent(indent);
        }
        CodeStyleFields.writeMargins(element, softMargins);
    }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof CommonCodeStyleSettings settings
                && CodeStyleFields.equal(this, settings)
                && Objects.equals(indentOptions, settings.indentOptions) && softMargins.equals(settings.softMargins);
    }
    @Override public int hashCode() { return Objects.hash(CodeStyleFields.hash(this), indentOptions, softMargins); }

    public static class IndentOptions implements Cloneable {
        public static final IndentOptions DEFAULT_INDENT_OPTIONS = new IndentOptions();
        private static final Key<IndentOptions> DOCUMENT_OPTIONS = Key.create("INDENT_OPTIONS_KEY");

        // Field declarations shared by the IntelliJ IDEA and WebStorm SDKs.
        public int INDENT_SIZE = 4;
        public int CONTINUATION_INDENT_SIZE = 8;
        public int TAB_SIZE = 4;
        public boolean USE_TAB_CHARACTER = false;
        public boolean SMART_TABS = false;
        public int LABEL_INDENT_SIZE = 0;
        public boolean LABEL_INDENT_ABSOLUTE = false;
        public boolean USE_RELATIVE_INDENTS = false;
        public boolean KEEP_INDENTS_ON_EMPTY_LINES = false;
        public int DECLARATION_PARAMETER_INDENT = -1;
        public int GENERIC_TYPE_PARAMETER_INDENT = -1;
        public int CALL_PARAMETER_INDENT = -1;
        public int CHAINED_CALL_INDENT = -1;
        public int ARRAY_ELEMENT_INDENT = -1;

        private boolean overrideLanguageOptions;
        private FileIndentOptionsProvider provider;

        @Override public Object clone() { return copy(); }

        IndentOptions copy() {
            try { return (IndentOptions) super.clone(); }
            catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
        }

        public void copyFrom(IndentOptions source) {
            copyPublicFields(source, this);
            overrideLanguageOptions = source.overrideLanguageOptions;
            provider = source.provider;
        }

        public void readExternal(Element element) { deserialize(element); }
        public void writeExternal(Element element) { serialize(element, DEFAULT_INDENT_OPTIONS); }
        public void serialize(Element element, IndentOptions defaults) { CodeStyleFields.write(element, this, defaults); }
        public void deserialize(Element element) { CodeStyleFields.read(element, this); }

        public FileIndentOptionsProvider getFileIndentOptionsProvider() { return provider; }
        void setFileIndentOptionsProvider(FileIndentOptionsProvider value) { provider = value; }
        public boolean isOverrideLanguageOptions() { return overrideLanguageOptions; }
        public void setOverrideLanguageOptions(boolean value) { overrideLanguageOptions = value; }

        public void associateWithDocument(Document document) { document.putUserData(DOCUMENT_OPTIONS, this); }
        public static IndentOptions retrieveFromAssociatedDocument(Document document) {
            return document == null ? null : document.getUserData(DOCUMENT_OPTIONS);
        }
        public static IndentOptions retrieveFromAssociatedDocument(PsiFile file) {
            var project = file.getProject();
            return project == null || project.isDisposed() ? null
                    : retrieveFromAssociatedDocument(PsiDocumentManager.getInstance(project).getDocument(file));
        }

        @Override public boolean equals(Object other) {
            return this == other || other instanceof IndentOptions options && CodeStyleFields.equal(this, options);
        }
        @Override public int hashCode() { return CodeStyleFields.hash(this); }
    }
}
