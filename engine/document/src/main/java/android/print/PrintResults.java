package android.print;

import java.util.function.Consumer;

/**
 * Lets the app take a web page's PDF from Android's print system without the print screen.
 *
 * Android's two callbacks are public, and an app can only not create them, because their constructors are left out of
 * the public interface. A class in the same package can. Android lists both constructors as "unsupported", which means
 * that they work and could be closed one day. HtmlPages then falls back to a simpler way.
 */
public final class PrintResults {
    private PrintResults() {}

    /** Gives {@code onEnd} null for success, or a reason. */
    public static PrintDocumentAdapter.LayoutResultCallback layout(Consumer<String> onEnd) {
        return new PrintDocumentAdapter.LayoutResultCallback() {
            @Override
            public void onLayoutFinished(PrintDocumentInfo info, boolean changed) {
                onEnd.accept(null);
            }

            @Override
            public void onLayoutFailed(CharSequence error) {
                onEnd.accept("Layout failed");
            }

            @Override
            public void onLayoutCancelled() {
                onEnd.accept("Layout cancelled");
            }
        };
    }

    /** Gives {@code onEnd} null for success, or a reason. */
    public static PrintDocumentAdapter.WriteResultCallback write(Consumer<String> onEnd) {
        return new PrintDocumentAdapter.WriteResultCallback() {
            @Override
            public void onWriteFinished(PageRange[] pages) {
                onEnd.accept(pages.length == 0 ? "No pages" : null);
            }

            @Override
            public void onWriteFailed(CharSequence error) {
                onEnd.accept("Writing failed");
            }

            @Override
            public void onWriteCancelled() {
                onEnd.accept("Writing cancelled");
            }
        };
    }
}
