package io.audd.models;

/** An airplay report as a CSV or Excel file. */
public final class StreamReportFile {
    private final String filename;
    private final byte[] content;

    public StreamReportFile(String filename, byte[] content) {
        this.filename = filename;
        this.content = content;
    }

    /** A name for the file, for example {@code audd-airplay-20261201-20261231.csv}. It never has a folder. */
    public String filename() { return filename; }

    /** The file itself. */
    public byte[] content() { return content; }
}
