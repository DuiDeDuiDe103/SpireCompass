package com.spire.copilot.knowledge.ingest;

import java.util.List;

public interface FactParser {

    List<FactBlock> parse(String text);
}
