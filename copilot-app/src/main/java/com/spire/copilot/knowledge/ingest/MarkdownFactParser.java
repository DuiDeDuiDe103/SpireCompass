package com.spire.copilot.knowledge.ingest;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Block;
import org.commonmark.node.BulletList;
import org.commonmark.node.Document;
import org.commonmark.node.Heading;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.text.TextContentRenderer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Parses markdown into fact blocks grouped under their heading path. */
public class MarkdownFactParser implements FactParser {

    private static final List<org.commonmark.Extension> EXTENSIONS = List.of(TablesExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();
    private static final TextContentRenderer RENDERER = TextContentRenderer.builder()
            .extensions(EXTENSIONS)
            .build();

    @Override
    public List<FactBlock> parse(String text) {
        List<FactBlock> blocks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return blocks;
        }
        Node root = PARSER.parse(text);
        Deque<String[]> headingStack = new ArrayDeque<>();
        for (Node node = root.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof Heading heading) {
                int level = heading.getLevel();
                while (!headingStack.isEmpty()
                        && Integer.parseInt(headingStack.peek()[0]) >= level) {
                    headingStack.pop();
                }
                headingStack.push(new String[]{String.valueOf(level), plainText(heading)});
            } else if (node instanceof BulletList || node instanceof OrderedList) {
                for (Node item = node.getFirstChild(); item != null; item = item.getNext()) {
                    if (item instanceof ListItem) {
                        addBlock(blocks, headingPath(headingStack), renderListItem(item));
                    }
                }
            } else if (node instanceof Block) {
                addBlock(blocks, headingPath(headingStack), RENDERER.render(node));
            }
        }
        return blocks;
    }

    private static void addBlock(List<FactBlock> blocks, List<String> path, String rendered) {
        String trimmed = rendered == null ? "" : rendered.trim();
        if (!trimmed.isEmpty()) {
            blocks.add(FactBlock.text(path, trimmed));
        }
    }

    private static String renderListItem(Node item) {
        StringBuilder sb = new StringBuilder("- ");
        for (Node child = item.getFirstChild(); child != null; child = child.getNext()) {
            String rendered = RENDERER.render(child).trim();
            if (!rendered.isEmpty()) {
                if (sb.length() > 2) {
                    sb.append(' ');
                }
                sb.append(rendered);
            }
        }
        return sb.toString().trim();
    }

    private static List<String> headingPath(Deque<String[]> stack) {
        List<String> path = new ArrayList<>(stack.size());
        for (String[] entry : stack) {
            path.add(entry[1]);
        }
        java.util.Collections.reverse(path);
        return List.copyOf(path);
    }

    private static String plainText(Heading heading) {
        return RENDERER.render(heading).trim();
    }
}
