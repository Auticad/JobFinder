package com.jobfinder.cvtailor;

import com.jobfinder.candidate.TextCleaner;

import java.util.ArrayList;
import java.util.List;

/**
 * Il testo di un CV adattato è testo semplice con tre convenzioni: «# » il nome, «## » il titolo di una sezione, «- » una voce
 * di elenco. Qui si normalizza quello che arriva dal modello o dall'utente e lo si scompone in blocchi per l'esportazione.
 */
final class CvText {

    enum Type { TITLE, HEADING, BULLET, PARAGRAPH, BLANK }

    record Block(Type type, String text) {}

    private CvText() {}

    /** Ripulisce il testo: caratteri strani, grassetti, punti elenco e intestazioni portati alla forma standard. */
    static String normalize(String raw) {
        String text = TextCleaner.multiline(raw == null ? "" : raw);
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            String t = line.replace("**", "").replace("__", "").stripTrailing();
            String s = t.stripLeading();
            if (s.startsWith("###")) {
                t = "## " + s.replaceFirst("^#+\\s*", "");
            } else if (s.startsWith("## ") || s.startsWith("# ")) {
                t = s;
            } else if (s.startsWith("* ") || s.startsWith("• ") || s.startsWith("– ") || s.startsWith("— ")) {
                t = "- " + s.substring(2).strip();
            } else if (s.startsWith("- ")) {
                t = "- " + s.substring(2).strip();
            }
            out.append(t).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    static List<Block> parse(String content) {
        List<Block> blocks = new ArrayList<>();
        for (String line : normalize(content).split("\n", -1)) {
            String t = line.strip();
            if (t.isEmpty()) {
                if (!blocks.isEmpty() && blocks.get(blocks.size() - 1).type() != Type.BLANK) blocks.add(new Block(Type.BLANK, ""));
            } else if (t.startsWith("## ")) {
                blocks.add(new Block(Type.HEADING, t.substring(3).strip()));
            } else if (t.startsWith("# ")) {
                blocks.add(new Block(Type.TITLE, t.substring(2).strip()));
            } else if (t.startsWith("- ")) {
                blocks.add(new Block(Type.BULLET, t.substring(2).strip()));
            } else {
                blocks.add(new Block(Type.PARAGRAPH, t));
            }
        }
        while (!blocks.isEmpty() && blocks.get(blocks.size() - 1).type() == Type.BLANK) blocks.remove(blocks.size() - 1);
        return blocks;
    }
}
