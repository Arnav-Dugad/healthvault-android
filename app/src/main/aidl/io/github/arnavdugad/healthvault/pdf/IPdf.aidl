package io.github.arnavdugad.healthvault.pdf;
import android.graphics.Bitmap;
import android.os.ParcelFileDescriptor;

interface IPdf {
    /** Number of pages, or a negative number: -1 cannot be read, -2 needs a password. */
    int pages(in ParcelFileDescriptor pdf);
    @nullable Bitmap render(in ParcelFileDescriptor pdf, int page, int width);
}
