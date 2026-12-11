package nz.karthik.dmonly.notifs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.List;

public class OutboxTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final long NOW = 1_765_000_000_000L;
    private static final long SENT = NOW - 60_000L;

    private Outbox outbox() throws Exception {
        File dir = tmp.newFolder();
        return new Outbox(new File(dir, "queue.json"), new File(dir, "seen.json"));
    }

    /** Instagram names the same person "staara_" in one update and "taara <3" in the next. */
    @Test
    public void sameMessageUnderUsernameAndDisplayNameIsQueuedOnce() throws Exception {
        Outbox.Msg asUsername = Outbox.Msg.of("instagram", "staara_", "staara_", "", "see you at 6?", SENT, true);
        Outbox.Msg asDisplayName = Outbox.Msg.of("instagram", "taara <3", "taara <3", "", "see you at 6?", SENT, true);

        assertEquals(asUsername.id, asDisplayName.id);

        Outbox o = outbox();
        assertEquals(1, o.add(List.of(asUsername), NOW));
        assertEquals(0, o.add(List.of(asDisplayName), NOW + 1_000L));
        assertEquals(1, o.size());
    }

    @Test
    public void differentTextOrTimeOrAppStillCountsAsNew() throws Exception {
        Outbox.Msg a = Outbox.Msg.of("instagram", "staara_", "staara_", "", "see you at 6?", SENT, true);
        Outbox.Msg otherText = Outbox.Msg.of("instagram", "staara_", "staara_", "", "see you at 7?", SENT, true);
        Outbox.Msg otherTime = Outbox.Msg.of("instagram", "staara_", "staara_", "", "see you at 6?", SENT + 1, true);
        Outbox.Msg otherApp = Outbox.Msg.of("messenger", "staara_", "staara_", "", "see you at 6?", SENT, true);

        assertNotEquals(a.id, otherText.id);
        assertNotEquals(a.id, otherTime.id);
        assertNotEquals(a.id, otherApp.id);

        Outbox o = outbox();
        assertEquals(4, o.add(Arrays.asList(a, otherText, otherTime, otherApp), NOW));
    }
}
