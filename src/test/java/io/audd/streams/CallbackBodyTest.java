package io.audd.streams;

import io.audd.errors.AudDSerializationError;
import io.audd.models.CallbackEvent;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How much {@code parseCallback(InputStream)} reads of a request. */
class CallbackBodyTest {
    private static final int MIB = 1024 * 1024;
    private static final byte[] PLAY = ("{\"status\":\"success\",\"result\":{\"radio_id\":7,"
        + "\"results\":[{\"artist\":\"Björk\",\"title\":\"Jóga\"}]}}").getBytes(StandardCharsets.UTF_8);

    /** A play, then spaces up to {@code size} bytes: still valid JSON. It counts what was read, and if it was closed. */
    private static final class Body extends InputStream {
        private final long size;
        private long read;
        private boolean closed;

        Body(long size) {
            this.size = size;
        }

        @Override
        public int read() {
            if (read >= size) return -1;
            int i = (int) read++;
            return i < PLAY.length ? PLAY[i] & 0xff : ' ';
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    @Test
    void aBodyOfOneMebibyteIsRead_andTheStreamStaysOpen() {
        Body body = new Body(MIB);
        CallbackEvent event = Streams.parseCallback(body);
        assertThat(event.match().orElseThrow().song().title()).isEqualTo("Jóga");
        assertThat(body.closed).isFalse();
    }

    @Test
    void aLargerBodyIsAnError_andIsNotReadToItsEnd() {
        Body body = new Body(40L * MIB);
        assertThatThrownBy(() -> Streams.parseCallback(body))
            .isInstanceOf(AudDSerializationError.class)
            .hasMessageContaining("callback body is larger than 1 MiB");
        assertThat(body.read).isLessThanOrEqualTo(MIB + 1L);
    }

    @Test
    void bytesThatAreInMemoryAlreadyCanHaveAnySize() {
        byte[] large = Arrays.copyOf(PLAY, 2 * MIB);
        Arrays.fill(large, PLAY.length, large.length, (byte) ' ');
        assertThat(Streams.parseCallback(large).match().orElseThrow().song().title()).isEqualTo("Jóga");
    }

    @Test
    void aConnectionThatBreaksIsAnErrorThatSaysSo() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("connection reset");
            }
        };
        assertThatThrownBy(() -> Streams.parseCallback(broken))
            .isInstanceOf(AudDSerializationError.class)
            .hasMessageContaining("connection reset");
        assertThatThrownBy(() -> Streams.parseCallback(new ByteArrayInputStream(new byte[0])))
            .hasMessageContaining("callback body is empty");
    }
}
