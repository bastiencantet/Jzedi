package messages;

import java.util.ListResourceBundle;

/** English labels for the hosted spelling settings. */
public final class SpellCheckerBundle extends ListResourceBundle {
    @Override protected Object[][] getContents() {
        return new Object[][] {
            {"spelling", "Spelling"},
            {"use.single.dictionary", "Save words to one dictionary"},
            {"add.dictionary.description", "Custom dictionaries (word lists{0})"},
            {"settings.tab.accepted.words", "Accepted words"},
            {"link.to.inspection.settings", "Spelling inspection settings"},
            {"dictionary.name.project.level", "project-level"},
            {"dictionary.name.application.level", "application-level"}
        };
    }
}
