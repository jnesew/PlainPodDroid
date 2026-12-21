package io.github.jnesew.plainpoddroid.ui;

import android.test.InstrumentationTestCase;
import android.util.SparseArray;
import android.widget.EditText;
import io.github.jnesew.plainpoddroid.R;
import io.github.jnesew.plainpoddroid.core.auth.BasicFeedLogin;
import io.github.jnesew.plainpoddroid.core.network.CanonicalHttpsUrl;

@SuppressWarnings("deprecation")
public final class FeedLoginEditorTest extends InstrumentationTestCase {
    public void testChangingFeedClearsAllDraftFieldsAndDisablesLogin() throws Throwable {
        runTestOnUiThread(() -> {
            try {
                var context = getInstrumentation().getTargetContext();
                var input = new EditText(context);
                var editor = new FeedLoginEditor(context, () -> {});
                editor.bindSource(input, () -> {});
                for (String replacement : new String[]{"https://feed.example/other", "https://other.example/rss"}) {
                    input.setText("https://feed.example/rss");
                    editor.findViewById(R.id.login_enabled).performClick();
                    ((EditText) editor.findViewById(R.id.login_username)).setText("user");
                    ((EditText) editor.findViewById(R.id.login_password)).setText("fixture");
                    ((EditText) editor.findViewById(R.id.login_audio_scope)).setText("https://media.example/");
                    assertNotNull(editor.read(CanonicalHttpsUrl.parse("https://feed.example/rss")));
                    input.setText(replacement);
                    assertNull(editor.read(CanonicalHttpsUrl.parse(replacement)));
                    for (int field : new int[]{R.id.login_username, R.id.login_password, R.id.login_audio_scope})
                        assertEquals("", ((EditText) editor.findViewById(field)).getText().toString());
                }
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }

    public void testSavedLoginKeepsPasswordOutOfFieldsAndViewState() throws Throwable {
        runTestOnUiThread(() -> {
            try {
                var owner = CanonicalHttpsUrl.parse("https://feed.example/rss");
                var login = new BasicFeedLogin(owner, "user", "test-password", null);
                var editor = new FeedLoginEditor(getInstrumentation().getTargetContext(), () -> { });
                editor.setExisting(login);
                assertEquals("", ((EditText) editor.findViewById(R.id.login_password)).getText().toString());
                assertTrue(login.sameLogin(editor.read(owner)));
                SparseArray<android.os.Parcelable> state = new SparseArray<>(); editor.saveHierarchyState(state);
                var replacement = new FeedLoginEditor(getInstrumentation().getTargetContext(), () -> { });
                replacement.restoreHierarchyState(state);
                assertNull(replacement.read(owner));
                assertEquals("", ((EditText) replacement.findViewById(R.id.login_username)).getText().toString());
                editor.clear(); assertNull(editor.read(owner));
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }
}
