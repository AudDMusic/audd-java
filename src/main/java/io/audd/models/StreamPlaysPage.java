package io.audd.models;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.List;

/** One page of stored plays. */
public final class StreamPlaysPage extends ForwardCompatible {
    @JsonProperty("next_cursor") public String nextCursor;

    private List<StreamPlay> plays = Collections.emptyList();

    /** The plays of this page. Possibly empty, also when more pages follow; never null. */
    public List<StreamPlay> plays() { return plays; }

    /** Pass it as {@code cursor} to get the next page. {@code null} on the last page. */
    public String nextCursor() { return nextCursor; }

    /** Internal: invoked by the parser. */
    public void setPlays(List<StreamPlay> plays) { this.plays = plays; }
}
