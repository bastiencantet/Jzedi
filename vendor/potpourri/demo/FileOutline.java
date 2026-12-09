package demo;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.psi.*;
import java.awt.BorderLayout;
import java.util.ArrayList;
import javax.swing.*;

public final class FileOutline extends AnAction {
    @Override public void actionPerformed(AnActionEvent event) {
        PsiFile file = event.getRequiredData(CommonDataKeys.PSI_FILE);
        var lines = new ArrayList<String>();
        for (PsiElement child : file.getChildren()) {
            String first = child.getText().split("\\R", 2)[0].strip();
            if (first.isEmpty()) continue;
            lines.add(child.getTextRange().getStartOffset() + "   " +
                    child.getNode().getElementType() + "   " + first);
            if (lines.size() == 100) break;
        }
        new DialogWrapper(event.getProject()) {
            { setTitle("File Outline"); init(); }
            @Override protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout());
                panel.add(new JLabel(file.getName() + "   ·   " + lines.size() + " entries   ·   UTF-16 offsets"), BorderLayout.NORTH);
                panel.add(new JScrollPane(new JList<>(lines.toArray(String[]::new))), BorderLayout.CENTER);
                return panel;
            }
        }.show();
    }
}
