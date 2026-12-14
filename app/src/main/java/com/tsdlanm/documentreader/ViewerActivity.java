package com.tsdlanm.documentreader;

import android.Manifest;
import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.tsdlanm.documentreader.docx.DocModel;
import com.tsdlanm.documentreader.docx.DocPageView;
import com.tsdlanm.documentreader.docx.DocxAdapter;
import com.tsdlanm.documentreader.docx.DocxParser;
import com.tsdlanm.documentreader.docx.FontMatch;
import com.tsdlanm.documentreader.docx.PageLayout;
import com.tsdlanm.documentreader.docx.PptxParser;
import com.tsdlanm.documentreader.pdf.PdfAnnotations;
import com.tsdlanm.documentreader.pdf.PdfEngine;
import com.tsdlanm.documentreader.pdf.PdfOverlay;
import com.tsdlanm.documentreader.pdf.PdfView;
import com.tsdlanm.documentreader.util.AndroidXml;
import com.tsdlanm.documentreader.util.DocumentLimits;
import com.tsdlanm.documentreader.util.MemoryBudget;
import com.tsdlanm.documentreader.util.Tasks;
import com.tsdlanm.documentreader.util.ZipParts;
import com.tsdlanm.documentreader.xlsx.CellPanel;
import com.tsdlanm.documentreader.xlsx.RowAxis;
import com.tsdlanm.documentreader.xlsx.SheetData;
import com.tsdlanm.documentreader.xlsx.SheetView;
import com.tsdlanm.documentreader.xlsx.XlsxWorkbook;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/** Opens one document and shows it with the matching viewer. */
public final class ViewerActivity extends Activity {
    private static final int REQUEST_STORAGE = 2;
    private static final int MENU_GO_TO = 1, MENU_BIGGER = 2, MENU_SMALLER = 3, MENU_MODE = 4, MENU_SEARCH = 5;

    /** Everything produced by the background load; owned by the activity once delivered. */
    private static final class Loaded {
        DocumentType type = DocumentType.UNKNOWN;
        String name;
        RecentFiles.Position position;
        int sheetIndex;
        int error;
        boolean notFound;
        PdfEngine pdf;
        ZipFile zip;
        File temp;
        /** Copy of a PDF with its annotations drawn in; see {@link PdfAnnotations}. */
        File flattened;
        DocModel.Document doc;
        DocModel.Reader reader;
        int batchSize;
        /** Print layout of {@link #doc} (laid out after loading); null if it failed or is empty. */
        PageLayout pages;
        XlsxWorkbook workbook;
        SheetData firstSheet;
    }

    private Uri uri;
    private String name;
    private FrameLayout root;
    private ProgressBar progress;
    private TextView message;
    private boolean destroyed;
    private final AtomicBoolean cancelled = new AtomicBoolean();

    private Loaded loaded;
    private PdfView pdfView;
    private DocPageView docPages;
    private ListView docList;
    private DocxAdapter docAdapter;
    private SheetView sheetView;
    private CellPanel cellPanel;
    private SheetData sheetData;
    private TextView sheetMessage;
    private LinearLayout tabs;
    private int currentSheet;
    private AtomicBoolean sheetStop = new AtomicBoolean();
    private AtomicBoolean filterStop = new AtomicBoolean();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // The toolbar floats over the document, so hiding or showing it never moves the page.
        getWindow().requestFeature(android.view.Window.FEATURE_ACTION_BAR_OVERLAY);
        super.onCreate(savedInstanceState);
        FileSource.onStartup(this);
        // Office-compatible fonts; usually already cached, so ready before the layout needs them.
        FontMatch.prefetch(this);
        uri = uriFrom(getIntent());
        if (uri == null) {
            finish();
            return;
        }
        ActionBar bar = getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);

        root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.page_background));
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setTextColor(getColor(R.color.text_secondary));
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        int pad = dp(32);
        message.setPadding(pad, pad, pad, pad);
        message.setVisibility(View.GONE);
        root.addView(message, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);

        setTitle(R.string.app_name);

        if (needsStoragePermission()) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else {
            load();
        }
    }

    private static Uri uriFrom(Intent intent) {
        if (intent == null) return null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Object stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream instanceof Uri) return (Uri) stream;
        }
        return intent.getData();
    }

    private boolean needsStoragePermission() {
        return "file".equals(uri.getScheme()) && Build.VERSION.SDK_INT <= 32
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode != REQUEST_STORAGE) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) load();
        else showMessage(getString(R.string.error_permission));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------- loading

    private void load() {
        progress.setVisibility(View.VISIBLE);
        message.setVisibility(View.GONE);
        final Context app = getApplicationContext();
        final Uri target = uri;
        final AtomicBoolean stop = cancelled;
        final String mime = getIntent().getType();
        Tasks.io().execute(() -> {
            final Loaded r = loadInBackground(app, target, mime, stop);
            Tasks.main(() -> onLoaded(r));
        });
    }

    private static Loaded loadInBackground(Context ctx, Uri uri, String mime, AtomicBoolean stop) {
        Loaded r = new Loaded();
        try {
            r.name = FileSource.displayName(ctx, uri);
            String label = DocumentType.labelFor(r.name, mime);
            r.position = RecentFiles.Position.load(ctx, uri);
            if (stop.get()) throw new java.io.InterruptedIOException();
            try (AssetFileDescriptor asset = FileSource.openAsset(ctx, uri);
                 BufferedInputStream in = new BufferedInputStream(asset.createInputStream(), 1024)) {
                r.type = FileSource.sniff(in);
                if (r.type == DocumentType.ZIP) {
                    File file = FileSource.readableFile(uri);
                    r.zip = file != null ? new ZipFile(file) : FileSource.tryDirectZip(asset);
                    if (r.zip == null) {
                        r.temp = FileSource.copyToCache(ctx, in, asset.getLength(), stop);
                        r.zip = new ZipFile(r.temp);
                    }
                } else if (r.type == DocumentType.PDF) {
                    openPdf(ctx, uri, r, stop, asset, in);
                }
            }
            switch (r.type) {
                case PDF:
                    break;
                case ZIP:
                    ZipParts.Load xml = new ZipParts.Load(AndroidXml.INSTANCE, stop);
                    if (DocxParser.isDocx(r.zip)) {
                        r.type = DocumentType.DOCX;
                        r.doc = DocxParser.readForPages(r.zip, xml, MemoryBudget.low(ctx) ? 160 : 480);
                        if (!r.doc.blocks.isEmpty()) r.pages = PageLayout.create(r.doc);
                    } else if (PptxParser.isPptx(r.zip)) {
                        r.type = DocumentType.PPTX;
                        r.reader = PptxParser.open(r.zip, xml, ctx.getString(R.string.chart));
                        r.batchSize = MemoryBudget.low(ctx) ? 6 : 16;
                        readFirstBatch(r);
                    } else if (XlsxWorkbook.isXlsx(r.zip)) {
                        r.type = DocumentType.XLSX;
                        r.workbook = XlsxWorkbook.open(r.zip, xml);
                        if (!r.workbook.sheets.isEmpty()) {
                            if (r.position.index < r.workbook.sheets.size()) r.sheetIndex = r.position.index;
                            r.firstSheet = r.workbook.loadSheet(r.sheetIndex, maxCells(), stop);
                        }
                    } else {
                        r.error = R.string.error_unsupported;
                    }
                    break;
                case LEGACY_OFFICE:
                    r.error = "Excel".equals(label) ? R.string.error_legacy_xls
                            : "PowerPoint".equals(label) ? R.string.error_legacy_ppt : R.string.error_legacy_doc;
                    break;
                default:
                    r.error = R.string.error_unsupported;
            }
        } catch (FileNotFoundException | SecurityException e) {
            r.error = R.string.error_not_found;
            r.notFound = true;
        } catch (DocumentLimits.LowSpace e) {
            r.error = R.string.error_cache_space;
        } catch (DocumentLimits.TooLarge e) {
            r.error = R.string.error_size_limit;
        } catch (OutOfMemoryError e) {
            r.error = R.string.error_too_large;
        } catch (Exception e) {
            r.error = R.string.error_open;
        }
        if (r.error != 0) closeLoaded(r);
        return r;
    }

    private static void readFirstBatch(Loaded r) throws IOException, org.xmlpull.v1.XmlPullParserException {
        // A bookmark must not turn a six-slide first batch into a 500-slide parse.
        r.doc = r.reader.next(r.batchSize);
        if (!r.reader.hasMore()) {
            r.reader.close();
            r.reader = null;
        }
        if (!r.doc.blocks.isEmpty()) {
            r.pages = PageLayout.create(r.doc);
        }
    }

    private static void openPdf(Context ctx, Uri uri, Loaded r, AtomicBoolean stop,
                                AssetFileDescriptor asset, InputStream in) throws IOException {
        ParcelFileDescriptor pfd = null;
        long size = asset.getParcelFileDescriptor().getStatSize();
        if (size >= 0 && asset.getStartOffset() == 0 && asset.getLength() == size) {
            try {
                pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
            } catch (FileNotFoundException | SecurityException e) {
                // The original stream remains available for copying.
            }
        }
        if (pfd != null) {
            try {
                r.pdf = PdfEngine.open(pfd);
                return;
            } catch (SecurityException e) {
                r.error = R.string.error_pdf_password;
                closeQuietly(pfd);
                return;
            } catch (IOException | RuntimeException e) {
                // Often a non-seekable stream (e.g. from a messaging app); retry on a local copy.
                closeQuietly(pfd);
            }
        }
        r.temp = FileSource.copyToCache(ctx, in, asset.getLength(), stop);
        ParcelFileDescriptor local = ParcelFileDescriptor.open(r.temp, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            r.pdf = PdfEngine.open(local);
        } catch (SecurityException e) {
            closeQuietly(local);
            r.error = R.string.error_pdf_password;
        } catch (IOException | RuntimeException e) {
            closeQuietly(local);
            throw e;
        }
    }

    private static void closeQuietly(ParcelFileDescriptor pfd) {
        try {
            pfd.close();
        } catch (IOException ignored) {
        }
    }

    /** Cells kept in memory per sheet, scaled to the heap so low-RAM phones do not run out. */
    private static long maxCells() {
        long perCell = 48;
        return Math.max(50_000L, Math.min(3_000_000L, Runtime.getRuntime().maxMemory() / 4 / perCell));
    }

    private static void closeLoaded(Loaded r) {
        if (r.pages != null) r.pages.cancel();
        if (r.reader != null) r.reader.close();
        r.reader = null;
        if (r.pdf != null) r.pdf.close();
        if (r.zip != null) {
            try {
                r.zip.close();
            } catch (IOException ignored) {
            }
        }
        if (r.temp != null) {
            //noinspection ResultOfMethodCallIgnored
            r.temp.delete();
        }
        if (r.flattened != null) {
            //noinspection ResultOfMethodCallIgnored
            r.flattened.delete();
        }
        r.pdf = null;
        r.zip = null;
        r.doc = null;
        r.pages = null;
        r.workbook = null;
        r.firstSheet = null;
    }

    private void onLoaded(Loaded r) {
        if (destroyed) {
            closeLoaded(r);
            return;
        }
        loaded = r;
        name = r.name;
        if (!TextUtils.isEmpty(name)) setTitle(name);
        progress.setVisibility(View.GONE);
        if (r.error != 0) {
            if (r.notFound) RecentFiles.remove(this, uri);
            showMessage(getString(r.error));
            return;
        }
        rememberRecent();
        resumeIndex = r.type == DocumentType.XLSX ? 0 : r.position.index;
        switch (r.type) {
            case PDF:
                showPdf(r.pdf);
                if (resumeIndex > 0) afterLayout(pdfView, () -> {
                    if (!destroyed) {
                        pdfView.goToPage(Math.min(resumeIndex, pdfView.getPageCount() - 1));
                        resumeIndex = 0;
                    }
                });
                readAnnotations(r);
                break;
            case DOCX:
            case PPTX:
                showDocx(r);
                break;
            case XLSX:
                showXlsx(r);
                break;
            default:
                break;
        }
        invalidateOptionsMenu();
    }

    /** Scroll offsets depend on the measured viewport, which can still be empty after post(). */
    private static void afterLayout(View view, Runnable action) {
        if (view.getWidth() > 0 && view.getHeight() > 0) {
            action.run();
            return;
        }
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (right <= left || bottom <= top) return;
                v.removeOnLayoutChangeListener(this);
                action.run();
            }
        });
    }

    private void rememberRecent() {
        boolean persisted = "file".equals(uri.getScheme());
        if (!persisted) {
            for (UriPermission p : getContentResolver().getPersistedUriPermissions()) {
                if (p.getUri().equals(uri) && p.isReadPermission()) {
                    persisted = true;
                    break;
                }
            }
        }
        if (!persisted) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                persisted = true;
            } catch (SecurityException ignored) {
                // Temporary access only (e.g. opened from another app): cannot reopen later.
            }
        }
        if (persisted) RecentFiles.add(this, uri, TextUtils.isEmpty(name) ? uri.toString() : name);
    }

    private void showMessage(String text) {
        progress.setVisibility(View.GONE);
        message.setText(text);
        message.setVisibility(View.VISIBLE);
    }

    // ----------------------------------------------------------------- PDF

    private void showPdf(final PdfEngine engine) {
        pdfView = new PdfView(this);
        pdfView.setEngine(engine);
        pdfView.setTopInset(toolbarHeight());
        pdfView.setOnPageChangeListener(page -> {
            ActionBar bar = getActionBar();
            if (bar != null) bar.setSubtitle(getString(R.string.page_of, page + 1, engine.pageCount));
        });
        root.addView(pdfView, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /**
     * After the PDF shows: finds its links and, if it has annotations (signature stamps, filled
     * forms, highlights), renders an incremental update over the original bytes.
     */
    private void readAnnotations(final Loaded r) {
        final Context app = getApplicationContext();
        final Uri source = uri;
        final int pageCount = r.pdf.pageCount;
        Tasks.io().execute(() -> {
            PdfAnnotations.Result res = null;
            PdfEngine flat = null;
            File out = null;
            ParcelFileDescriptor pfd = null;
            FileInputStream in = null;
            try {
                if (r.temp != null) {
                    in = new FileInputStream(r.temp);
                } else {
                    pfd = app.getContentResolver().openFileDescriptor(source, "r");
                    if (pfd == null) throw new IOException("Cannot open");
                    in = new FileInputStream(pfd.getFileDescriptor());
                }
                res = PdfAnnotations.forViewer(in.getChannel(), pageCount,
                        () -> FileSource.annotationCopy(app), cancelled);
                if (res != null) out = res.flattened;
                if (res != null && (res.update != null || out != null) && !cancelled.get()) {
                    // Avoid a full file copy for small updates. The proxy owns a duplicate descriptor.
                    if (Build.VERSION.SDK_INT >= 26 && res.update != null) {
                        try {
                            flat = PdfOverlay.open(app, in, res.update);
                            if (flat.pageCount != pageCount) {
                                flat.close();
                                flat = null;
                            }
                        } catch (IOException | RuntimeException ignored) {
                            // Some devices or providers cannot proxy this file. Use the disk fallback.
                        }
                    }
                    if (flat == null && !cancelled.get()) {
                        if (out == null) {
                            out = FileSource.annotationCopy(app);
                            PdfAnnotations.writeCopy(in.getChannel(), res.update, out, cancelled);
                        }
                        ParcelFileDescriptor copy = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY);
                        try {
                            flat = PdfEngine.open(copy);
                        } catch (IOException | RuntimeException | OutOfMemoryError error) {
                            closeQuietly(copy);
                            throw error;
                        }
                        if (flat.pageCount != pageCount) {
                            flat.close();
                            flat = null;
                        }
                    }
                }
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                // Shown without them, as before.
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                    }
                }
                if (pfd != null) closeQuietly(pfd);
            }
            if (flat == null && out != null) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
            }
            final PdfAnnotations.Result result = res;
            final PdfEngine engine = flat;
            final File file = out;
            Tasks.main(() -> {
                if (destroyed || loaded != r || pdfView == null || r.pdf == null) {
                    if (engine != null) engine.close();
                    if (file != null) {
                        //noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                    return;
                }
                if (engine != null) {
                    PdfEngine old = r.pdf;
                    r.pdf = engine;
                    r.flattened = file;
                    pdfView.replaceEngine(engine, result.changed);
                    old.close();
                }
                if (result != null) pdfView.setLinks(result.links, this::confirmLink);
            });
        });
    }

    /** Asks before leaving for a web address, which shows where the link really goes. */
    private void confirmLink(String address) {
        String a = address;
        if (!a.contains(":")) a = "http://" + a;
        final Uri target = Uri.parse(a);
        String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") && !scheme.equals("mailto") && !scheme.equals("tel")) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.link_open)
                .setMessage(a)
                .setPositiveButton(R.string.link_open_button, (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, target));
                    } catch (android.content.ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.link_no_app, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void askPage() {
        if (pdfView == null && docPages == null) return;
        // The visible count is unknown until hidden slides have been skipped. Ask first.
        boolean partialSlides = docPages != null && loaded.type == DocumentType.PPTX
                && (loaded.reader != null || readingMore || !layoutDone);
        final int count = pdfView != null ? pdfView.getPageCount() : docPages.getPageCount();
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (partialSlides) input.setHint(R.string.slide_number);
        else input.setHint(getString(R.string.page_hint, count));
        FrameLayout box = new FrameLayout(this);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.go_to_page)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    try {
                        int index = Math.max(1, Integer.parseInt(input.getText().toString().trim())) - 1;
                        jumpToPage(index);
                    } catch (NumberFormatException ignored) {
                    }
                })
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.show();
    }

    private void jumpToPage(int index) {
        if (pdfView != null) {
            pdfView.goToPage(Math.min(index, pdfView.getPageCount() - 1));
        } else if (docPages != null) {
            if (loaded.type == DocumentType.PPTX) {
                // Reuse the bookmark loader, including its bounded batches and EOF clamp.
                // A new request replaces a pending one, even while a batch is in flight.
                resumeIndex = index;
                if (index > 0) {
                    restoreDocumentPosition();
                    return;
                }
                progress.setVisibility(View.GONE);
            }
            docPages.goToPage(Math.min(index, docPages.getPageCount() - 1));
        }
    }

    // ---------------------------------------------------------------- DOCX

    private void showDocx(Loaded r) {
        if (r.doc.blocks.isEmpty()) {
            showMessage(getString(R.string.empty_document));
            return;
        }
        if (r.type == DocumentType.DOCX) {
            // Migrate old reading-list bookmarks to pages without displaying the list.
            if (r.position.readingMode) {
                pendingReadingRow = resumeIndex;
                resumeIndex = 0;
            }
            showDocPages();
        } else if (r.pages != null && !r.position.readingMode) {
            showDocPages();
        } else {
            showDocList();
        }
    }

    private int resumeIndex;
    private int pendingReadingRow = -1;
    private boolean readingMore, finishForPages;

    private void restoreDocumentPosition() {
        if (destroyed) return;
        if (docPages != null && pendingReadingRow >= 0) {
            if (laidOut.isEmpty() || (!layoutDone && laidOut.get(laidOut.size() - 1).readingStart <= pendingReadingRow)) return;
            int page = 0;
            while (page + 1 < laidOut.size() && laidOut.get(page + 1).readingStart <= pendingReadingRow) page++;
            resumeIndex = page;
            pendingReadingRow = -1;
        }
        if (resumeIndex <= 0) return;
        if (docList != null) {
            if (docAdapter.getCount() <= resumeIndex && (loaded.reader != null || readingMore)) {
                readMore();
                return;
            }
            docList.setSelection(Math.min(resumeIndex, Math.max(0, docAdapter.getCount() - 1)));
        } else if (docPages != null) {
            if (docPages.getWidth() == 0 || docPages.getHeight() == 0) return;
            if (!docPages.canRestorePage(resumeIndex)) {
                if (!layoutDone || readingMore) return;
                if (loaded.reader != null) {
                    progress.setVisibility(View.VISIBLE);
                    progress.bringToFront();
                    readMore();
                    return;
                }
            }
            if (!finishForPages) progress.setVisibility(View.GONE);
            docPages.goToPage(Math.min(resumeIndex, docPages.getPageCount() - 1));
        } else return;
        resumeIndex = 0;
    }

    private void requestNearEnd() {
        if (destroyed || loaded == null || loaded.reader == null || readingMore) return;
        if (finishForPages
                || (docList != null && docList.getLastVisiblePosition() + 17 >= docList.getCount())
                || (docPages != null && docPages.getCurrentPage() + 3 >= docPages.getPageCount())) {
            readMore();
        }
    }

    private void readMore() {
        if (readingMore || loaded.reader == null || destroyed) return;
        // Never modify the first set of blocks while the layout worker is traversing it.
        if (loaded.pages != null && layoutStarted && !layoutDone) return;
        final DocModel.Reader reader = loaded.reader;
        final int count = loaded.batchSize;
        final boolean slides = loaded.type == DocumentType.PPTX;
        final boolean layoutSlides = slides && layoutDone && loaded.pages != null;
        // The worker owns the cursor until delivery. No UI read can race its XML parser.
        loaded.reader = null;
        readingMore = true;
        Tasks.io().execute(() -> {
            try {
                DocumentLimits.checkHeap();
                DocModel.Document more = reader.next(count);
                PageLayout extra = layoutSlides && !more.blocks.isEmpty() ? PageLayout.build(more) : null;
                Tasks.main(() -> appendBatch(reader, more, extra, slides));
            } catch (Exception | OutOfMemoryError error) {
                reader.close();
                int messageId = error instanceof DocumentLimits.TooLarge || error instanceof OutOfMemoryError
                        ? R.string.error_too_large : R.string.error_open;
                Tasks.main(() -> {
                    if (destroyed) return;
                    readingMore = finishForPages = false;
                    resumeIndex = 0;
                    progress.setVisibility(View.GONE);
                    Toast.makeText(this, messageId, Toast.LENGTH_LONG).show();
                    ActionBar bar = getActionBar();
                    if (bar != null) bar.setSubtitle(R.string.partial_document);
                    invalidateOptionsMenu();
                });
            }
        });
    }

    private void appendBatch(DocModel.Reader reader, DocModel.Document more, PageLayout extra, boolean slides) {
        if (destroyed) {
            reader.close();
            return;
        }
        if (!slides || !more.blocks.isEmpty()) loaded.doc.append(more, slides);
        if (extra != null) {
            laidOut.addAll(extra.pages);
            if (docPages != null) docPages.addPages(extra.pages);
            else for (PageLayout.Page page : extra.pages) page.releaseLayout();
        }
        if (docAdapter != null) docAdapter.append(more.blocks);
        if (reader.hasMore()) {
            loaded.reader = reader;
        } else {
            reader.close();
            if (!slides) loaded.pages = PageLayout.create(loaded.doc);
        }
        readingMore = false;
        if (slides && finishForPages && docList != null) {
            finishForPages = false;
            progress.setVisibility(View.GONE);
            toggleDocMode();
        }
        if (docList != null && resumeIndex > 0) docList.post(this::restoreDocumentPosition);
        if (docPages != null && resumeIndex > 0) {
            restoreDocumentPosition();
            // An in-flight read owns the cursor. A null reader here does not mean EOF.
            if (readingMore) return;
        }
        updatePageSubtitle();
        if (loaded.reader == null) {
            progress.setVisibility(View.GONE);
            boolean pages = finishForPages;
            finishForPages = false;
            if (pages && docList != null) toggleDocMode();
            invalidateOptionsMenu();
        } else if (finishForPages) {
            readMore();
        } else if (docList != null) {
            docList.post(this::requestNearEnd);
        } else {
            requestNearEnd();
        }
    }

    /** Pages laid out so far (UI thread), kept for switching back from reading mode. */
    private final List<PageLayout.Page> laidOut = new ArrayList<>();
    private boolean layoutStarted, layoutDone;

    /** Print layout: pages like in Word. */
    private void showDocPages() {
        docPages = new DocPageView(this);
        docPages.setDocument(loaded.pages, loaded.zip);
        docPages.setTopInset(toolbarHeight());
        docPages.addPages(laidOut);
        docPages.setOnPageChangeListener(page -> {
            updatePageSubtitle();
            requestNearEnd();
        });
        root.addView(docPages, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (resumeIndex > 0 || pendingReadingRow >= 0) afterLayout(docPages, this::restoreDocumentPosition);
        if (!layoutStarted) {
            layoutStarted = true;
            // Waits briefly for the Office-compatible fonts, so the whole document uses one font.
            final PageLayout l = loaded.pages;
            FontMatch.whenReady(() -> {
                if (!destroyed && loaded != null && loaded.pages == l) startLayout(l);
            }, 1500);
        }
    }

    /** Lays the pages out in the background, showing each batch as soon as it is ready. */
    private void startLayout(final PageLayout l) {
        layoutStarted = true;
        Tasks.io().execute(() -> {
            try {
                l.layout(batch -> Tasks.main(() -> {
                    if (destroyed || loaded == null || loaded.pages != l) return;
                    laidOut.addAll(batch);
                    if (docPages != null) docPages.addPages(batch);
                    else for (PageLayout.Page page : batch) page.releaseLayout();
                    if (docPages != null) restoreDocumentPosition();
                    updatePageSubtitle();
                    invalidateOptionsMenu();
                }));
                Tasks.main(() -> {
                    if (destroyed || loaded == null || loaded.pages != l) return;
                    layoutDone = true;
                    restoreDocumentPosition();
                    updatePageSubtitle();
                    requestNearEnd();
                });
            } catch (RuntimeException | OutOfMemoryError e) {
                // Keep any finished Word pages. Never switch modes implicitly for a DOCX.
                Tasks.main(() -> {
                    if (destroyed || loaded == null || loaded.pages != l) return;
                    if (loaded.type == DocumentType.DOCX) {
                        layoutDone = true;
                        progress.setVisibility(View.GONE);
                        if (laidOut.isEmpty()) {
                            int error = e instanceof OutOfMemoryError ? R.string.error_too_large : R.string.error_open;
                            showMessage(getString(error));
                        } else {
                            restoreDocumentPosition();
                            ActionBar bar = getActionBar();
                            if (bar != null) bar.setSubtitle(R.string.partial_document);
                            Toast.makeText(this, R.string.partial_document, Toast.LENGTH_LONG).show();
                        }
                        invalidateOptionsMenu();
                        return;
                    }
                    if (docPages != null) toggleDocMode();
                    loaded.pages = null;
                    pendingReadingRow = -1;
                    progress.setVisibility(View.GONE);
                    invalidateOptionsMenu();
                    requestNearEnd();
                });
            }
        });
    }

    private void updatePageSubtitle() {
        ActionBar bar = getActionBar();
        if (bar == null || docPages == null || laidOut.isEmpty()) return;
        String text = getString(loaded.type == DocumentType.PPTX ? R.string.slide_of : R.string.page_of,
                docPages.getCurrentPage() + 1, laidOut.size());
        // More pages are still on the way.
        bar.setSubtitle(layoutDone && loaded.reader == null && !readingMore ? text : text + "…");
    }

    /** Switches between print layout and the flowing reading mode. */
    private void toggleDocMode() {
        if (docList != null && readingMore) {
            finishForPages = true;
            progress.setVisibility(View.VISIBLE);
            progress.bringToFront();
            readMore();
            return;
        }
        if (docPages != null) {
            int page = docPages.getCurrentPage();
            if (loaded.type == DocumentType.DOCX && page < laidOut.size()) {
                resumeIndex = laidOut.get(page).readingStart;
            }
            root.removeView(docPages);
            docPages.release();
            docPages = null;
            ActionBar bar = getActionBar();
            if (bar != null) bar.setSubtitle(null);
            showDocList();
        } else if (loaded.pages != null) {
            if (loaded.type == DocumentType.DOCX) {
                pendingReadingRow = Math.max(0, docList.getFirstVisiblePosition());
            }
            root.removeView(docList);
            if (docAdapter != null) docAdapter.release();
            docList = null;
            docAdapter = null;
            showDocPages();
        }
        invalidateOptionsMenu();
    }

    /** Reading mode: text reflowed to the screen width. */
    private void showDocList() {
        docList = new ListView(this);
        docList.setBackgroundColor(Color.WHITE);
        docList.setDivider(null);
        // Room for the floating toolbar above the first lines; they scroll under it.
        docList.setPadding(0, toolbarHeight(), 0, 0);
        docList.setClipToPadding(false);
        docList.setSelector(android.R.color.transparent);
        docList.setFastScrollEnabled(true);
        docList.setClipToPadding(false);
        int pad = dp(14);
        docList.setPadding(pad, dp(10), pad, dp(24));
        docList.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        root.addView(docList, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        bindDocAdapter(1f);
        if (resumeIndex > 0) docList.post(this::restoreDocumentPosition);
        docList.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (first + visible + 16 >= total) requestNearEnd();
            }
        });
    }

    private void bindDocAdapter(float scale) {
        int pad = dp(14);
        int width = getResources().getDisplayMetrics().widthPixels - 2 * pad;
        int first = docList.getFirstVisiblePosition();
        View top = docList.getChildAt(0);
        int offset = top == null ? 0 : top.getTop() - docList.getPaddingTop();
        if (docAdapter != null) docAdapter.release();
        docAdapter = new DocxAdapter(this, loaded.doc, loaded.zip, width);
        docAdapter.setTextScale(scale);
        docList.setAdapter(docAdapter);
        docList.setSelectionFromTop(first, offset);
    }

    // ---------------------------------------------------------------- XLSX

    private void showXlsx(Loaded r) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(getColor(R.color.surface));

        FrameLayout sheetArea = new FrameLayout(this);
        sheetView = new SheetView(this);
        sheetView.setZip(loaded.zip);
        // A sheet keeps its toolbar: the cells are drawn below it.
        sheetView.setTopInset(toolbarHeight());
        sheetView.setOnFilterListener(this::showFilter);
        sheetView.setOnCellSelectedListener((row, col, text) ->
                cellPanel.show(SheetData.columnName(col) + (row + 1), text));
        sheetArea.addView(sheetView);
        buildSearchBar(sheetArea);
        sheetMessage = new TextView(this);
        sheetMessage.setGravity(Gravity.CENTER);
        sheetMessage.setTextColor(getColor(R.color.text_secondary));
        sheetMessage.setText(R.string.sheet_empty);
        sheetMessage.setVisibility(View.GONE);
        sheetArea.addView(sheetMessage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        box.addView(sheetArea, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        // The tapped cell, between the sheet and its tabs.
        cellPanel = new CellPanel(this);
        box.addView(cellPanel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        if (r.workbook.sheets.size() > 1) {
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setBackgroundColor(getColor(R.color.header_bg));
            tabs = new LinearLayout(this);
            tabs.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < r.workbook.sheets.size(); i++) {
                final int index = i;
                TextView tab = new TextView(this);
                tab.setText(r.workbook.sheets.get(i).name);
                tab.setPadding(dp(16), dp(12), dp(16), dp(12));
                tab.setOnClickListener(v -> selectSheet(index));
                tabs.addView(tab);
            }
            scroll.addView(tabs);
            box.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        root.addView(box, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        if (r.workbook.sheets.isEmpty()) {
            sheetMessage.setVisibility(View.VISIBLE);
        } else {
            showSheet(r.sheetIndex, r.firstSheet);
            highlightTab();
            afterLayout(sheetView, () -> {
                if (!destroyed && currentSheet == r.sheetIndex) {
                    sheetView.restoreCell(r.position.row, r.position.column);
                }
            });
            r.firstSheet = null;
        }
    }

    private void selectSheet(final int index) {
        if (index == currentSheet && sheetData != null) return;
        sheetStop.set(true);
        filterStop.set(true);
        searchInput.removeCallbacks(searchLater);
        final AtomicBoolean stop = new AtomicBoolean();
        sheetStop = stop;
        currentSheet = index;
        highlightTab();
        searchCancel.set(true);
        hits = new int[0];
        searchCount.setText("");
        cellPanel.hide();
        sheetData = null;
        sheetView.setData(null);
        sheetMessage.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        progress.bringToFront();
        final XlsxWorkbook wb = loaded.workbook;
        Tasks.io().execute(() -> {
            SheetData data = null;
            int error = R.string.error_open;
            try {
                data = wb.loadSheet(index, maxCells(), stop);
            } catch (DocumentLimits.TooLarge e) {
                error = R.string.error_size_limit;
            } catch (OutOfMemoryError e) {
                error = R.string.error_too_large;
            } catch (Exception ignored) {
                // Shown as an empty sheet with an error below.
            }
            final int errorMessage = error;
            final SheetData result = data;
            Tasks.main(() -> {
                if (destroyed || stop.get()) return;
                progress.setVisibility(View.GONE);
                if (result == null) {
                    sheetMessage.setText(errorMessage);
                    sheetMessage.setVisibility(View.VISIBLE);
                    return;
                }
                showSheet(index, result);
            });
        });
    }

    private void showSheet(int index, SheetData data) {
        currentSheet = index;
        sheetData = data;
        highlightTab();
        sheetView.setData(data);
        cellPanel.hide();
        // The word being looked for is looked for on the new sheet too.
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) runSearch();
        sheetMessage.setText(R.string.sheet_empty);
        sheetMessage.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
        if (data.truncated) Toast.makeText(this, R.string.sheet_truncated, Toast.LENGTH_LONG).show();
    }

    /** The AutoFilter choices of a column: tick the values to show. */
    private void showFilter(int col) {
        final SheetData data = sheetData;
        if (data == null || data.filterRange == null) return;
        filterStop.set(true);
        AtomicBoolean stop = new AtomicBoolean();
        filterStop = stop;
        progress.setVisibility(View.VISIBLE);
        progress.bringToFront();
        Tasks.io().execute(() -> {
            try {
                List<String> values = data.filterValues(col, stop);
                if (values == null || stop.get()) return;
                Set<String> shown = data.filters.get(col);
                boolean[] checked = new boolean[values.size()];
                String[] labels = new String[values.size()];
                String blank = getString(R.string.filter_blank);
                for (int i = 0; i < values.size(); i++) {
                    if (stop.get()) return;
                    String value = values.get(i);
                    labels[i] = value.isEmpty() ? blank : value;
                    checked[i] = shown == null || shown.contains(value);
                }
                Tasks.main(() -> {
                    if (stop.get() || data != sheetData || destroyed) return;
                    progress.setVisibility(View.GONE);
                    displayFilter(data, col, values, labels, checked);
                });
            } catch (OutOfMemoryError error) {
                filterFailed(stop);
            }
        });
    }

    private void filterFailed(AtomicBoolean stop) {
        Tasks.main(() -> {
            if (stop.get() || destroyed) return;
            progress.setVisibility(View.GONE);
            Toast.makeText(this, R.string.error_too_large, Toast.LENGTH_LONG).show();
        });
    }

    private void displayFilter(SheetData data, int col, List<String> values, String[] labels, boolean[] checked) {
        if (values.isEmpty()) return;
        String header = data.text(data.filterRange[0], col);
        new AlertDialog.Builder(this)
                .setTitle(header == null || header.isEmpty() ? SheetData.columnName(col) : header)
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, which) -> applyFilter(data, col, values, checked))
                .setNeutralButton(R.string.filter_clear, (d, which) -> applyFilter(data, col, values, null))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void applyFilter(SheetData data, int col, List<String> values, boolean[] checked) {
        if (data != sheetData || destroyed) return;
        filterStop.set(true);
        AtomicBoolean stop = new AtomicBoolean();
        filterStop = stop;
        Map<Integer, Set<String>> next = new HashMap<>(data.filters);
        progress.setVisibility(View.VISIBLE);
        progress.bringToFront();
        Tasks.io().execute(() -> {
            try {
                next.remove(col);
                if (checked != null) {
                    Set<String> keep = new HashSet<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (stop.get()) return;
                        if (checked[i]) keep.add(values.get(i));
                    }
                    if (keep.size() != values.size()) next.put(col, keep);
                }
                RowAxis result = data.filteredHeights(next, stop);
                Tasks.main(() -> {
                    if (destroyed || stop.get() || data != sheetData) return;
                    progress.setVisibility(View.GONE);
                    if (result == null) return;
                    data.filters.clear();
                    data.filters.putAll(next);
                    data.rowHeights = result;
                    sheetView.rowsChanged();
                    cellPanel.hide();
                    if (searchBar.getVisibility() == View.VISIBLE) runSearch();
                });
            } catch (OutOfMemoryError error) {
                filterFailed(stop);
            }
        });
    }

    // -------------------------------------------------------------- search

    private LinearLayout searchBar;
    private EditText searchInput;
    private TextView searchCount;
    /** Found cells of the current sheet as row, column pairs, and the one in focus. */
    private int[] hits = new int[0];
    private int hitIndex;
    /** The text the current hits are for. */
    private String searched = "";
    private java.util.concurrent.atomic.AtomicBoolean searchCancel = new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable searchLater = this::runSearch;

    /** The search row under the toolbar; the sheet is drawn below it while it is open. */
    private void buildSearchBar(FrameLayout area) {
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackgroundColor(getColor(R.color.header_bg));
        searchBar.setPadding(dp(12), 0, dp(4), 0);
        searchBar.setVisibility(View.GONE);

        searchInput = new EditText(this);
        searchInput.setHint(R.string.search_hint);
        searchInput.setSingleLine(true);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchInput.setTextColor(getColor(R.color.header_text));
        searchInput.setHintTextColor(getColor(R.color.text_secondary));
        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                // Cancel immediately, then wait for a pause before scanning again.
                searchCancel.set(true);
                searched = "";
                hits = new int[0];
                searchCount.setText("");
                sheetView.setMatches(null, -1);
                searchInput.removeCallbacks(searchLater);
                searchInput.postDelayed(searchLater, 300);
            }
        });
        searchInput.setOnEditorActionListener((v, action, e) -> {
            searchInput.removeCallbacks(searchLater);
            // Enter goes to the next one, or searches first if the typing has not been searched yet.
            if (!searchInput.getText().toString().equals(searched)) runSearch();
            else stepHit(1);
            return true;
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        searchCount = new TextView(this);
        searchCount.setTextColor(getColor(R.color.text_secondary));
        searchCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        searchCount.setPadding(dp(8), 0, dp(8), 0);
        searchBar.addView(searchCount);

        searchBar.addView(searchButton("▲", R.string.search_prev, () -> stepHit(-1)));
        searchBar.addView(searchButton("▼", R.string.search_next, () -> stepHit(1)));
        searchBar.addView(searchButton("✕", R.string.search_close, this::closeSearch));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, searchBarHeight(),
                Gravity.TOP);
        lp.topMargin = toolbarHeight();
        area.addView(searchBar, lp);
    }

    private int searchBarHeight() {
        return dp(48);
    }

    private TextView searchButton(String label, int description, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setContentDescription(getString(description));
        b.setGravity(Gravity.CENTER);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTextColor(getColor(R.color.header_text));
        b.setMinWidth(dp(44));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return b;
    }

    private void openSearch() {
        if (searchBar == null) return;
        searchBar.setVisibility(View.VISIBLE);
        sheetView.setTopInset(toolbarHeight() + searchBarHeight());
        searchInput.requestFocus();
        android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im != null) im.showSoftInput(searchInput, 0);
        if (searchInput.length() > 0) runSearch();
    }

    private void closeSearch() {
        if (searchBar == null || searchBar.getVisibility() != View.VISIBLE) return;
        searchInput.removeCallbacks(searchLater);
        searchCancel.set(true);
        searchBar.setVisibility(View.GONE);
        sheetView.setTopInset(toolbarHeight());
        sheetView.setMatches(null, -1);
        hits = new int[0];
        android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
    }

    /** Looks for the typed text on the current sheet, off the main thread. */
    private void runSearch() {
        searchCancel.set(true);
        final String query = searchInput.getText().toString();
        searched = query;
        final SheetData data = sheetData;
        if (data == null || query.isEmpty()) {
            hits = new int[0];
            sheetView.setMatches(null, -1);
            searchCount.setText("");
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean();
        searchCancel = cancel;
        Tasks.io().execute(() -> {
            final int[] found = data.search(query, cancel);
            Tasks.main(() -> {
                if (destroyed || found == null || cancel.get() || data != sheetData) return;
                hits = found;
                hitIndex = 0;
                showHit();
            });
        });
    }

    private void stepHit(int by) {
        int n = hits.length / 2;
        if (n == 0) return;
        hitIndex = (hitIndex + by + n) % n;
        showHit();
    }

    private void showHit() {
        int n = hits.length / 2;
        sheetView.setMatches(hits, n == 0 ? -1 : hitIndex);
        if (n == 0) {
            searchCount.setText(R.string.search_none);
            return;
        }
        searchCount.setText(getString(n >= SheetData.MAX_HITS ? R.string.search_count_more : R.string.search_count,
                hitIndex + 1, n));
        sheetView.showCell(hits[hitIndex * 2], hits[hitIndex * 2 + 1]);
    }

    private void highlightTab() {
        if (tabs == null) return;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            boolean sel = i == currentSheet;
            t.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setTextColor(getColor(sel ? R.color.accent : R.color.header_text));
            t.setBackgroundColor(sel ? getColor(R.color.surface) : 0x00000000);
        }
    }

    // ---------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if ((pdfView != null && pdfView.getPageCount() > 1) || (docPages != null && docPages.getPageCount() > 1)) {
            menu.add(0, MENU_GO_TO, 0, R.string.go_to_page).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        }
        if (sheetView != null) {
            menu.add(0, MENU_SEARCH, 0, R.string.search).setIcon(android.R.drawable.ic_menu_search)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        if (docAdapter != null) {
            menu.add(0, MENU_SMALLER, 0, R.string.text_smaller).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, MENU_BIGGER, 0, R.string.text_bigger).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        }
        if (loaded != null && (loaded.pages != null || loaded.reader != null || readingMore)
                && (docPages != null || docList != null)) {
            menu.add(0, MENU_MODE, 0, docPages != null ? R.string.reading_mode : R.string.page_mode)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                finish();
                return true;
            case MENU_GO_TO:
                askPage();
                return true;
            case MENU_MODE:
                toggleDocMode();
                return true;
            case MENU_SEARCH:
                openSearch();
                return true;
            case MENU_BIGGER:
                if (docAdapter != null) docAdapter.setTextScale(docAdapter.getTextScale() + 0.15f);
                return true;
            case MENU_SMALLER:
                if (docAdapter != null) docAdapter.setTextScale(docAdapter.getTextScale() - 0.15f);
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation is handled in place (no reload); tables and images need the new width.
        if (docList != null && docAdapter != null) bindDocAdapter(docAdapter.getTextScale());
    }

    // ----------------------------------------------------------- toolbar

    /**
     * Any scroll hides the toolbar; a tap brings it back (or hides it). A sheet keeps its
     * toolbar: there a tap picks a cell.
     */
    private GestureDetector barTaps;
    private final android.graphics.Rect hit = new android.graphics.Rect();
    private float downX, downY;
    private boolean barGestureDone;

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        View doc = documentView();
        ActionBar bar = getActionBar();
        if (doc != null && bar != null && sheetView == null) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                doc.getGlobalVisibleRect(hit);
                barGestureDone = !hit.contains((int) ev.getRawX(), (int) ev.getRawY());
                downX = ev.getX();
                downY = ev.getY();
            }
            if (ev.getPointerCount() > 1) barGestureDone = true;
            if (!barGestureDone) {
                if (barTaps == null) {
                    barTaps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onSingleTapConfirmed(MotionEvent e) {
                            ActionBar b = getActionBar();
                            if (b == null) return false;
                            // The PDF view follows the link instead.
                            if (pdfView != null && pdfView.isLinkAt(e.getRawX(), e.getRawY())) return false;
                            if (b.isShowing()) b.hide();
                            else b.show();
                            return false;
                        }
                    });
                }
                barTaps.onTouchEvent(ev);
                float moved = (float) Math.hypot(ev.getX() - downX, ev.getY() - downY);
                if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && moved > dp(24)) {
                    bar.hide();
                    barGestureDone = true;
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    /** Height of the toolbar floating over the document (its room above the first page). */
    private int toolbarHeight() {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
            return TypedValue.complexToDimensionPixelSize(tv.data, getResources().getDisplayMetrics());
        }
        return dp(56);
    }

    /** The page or text view showing the document, or null (loading, message, or a sheet). */
    private View documentView() {
        if (pdfView != null) return pdfView;
        if (docPages != null) return docPages;
        if (docList != null && docList.getParent() != null) return docList;
        return null;
    }

    /** Back first closes the cell panel step by step, then leaves. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
        } else if (cellPanel != null && cellPanel.isExpanded()) {
            cellPanel.setExpanded(false);
        } else if (cellPanel != null && cellPanel.isOpen()) {
            cellPanel.hide();
            sheetView.clearSelection();
        } else {
            // Leaves the app instead of going back to its home screen. Opened from another app,
            // only this viewer closes and that app shows again.
            finishAffinity();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (pdfView != null) pdfView.trimMemory(level);
        if (docPages != null) docPages.trimMemory(level);
        if (docAdapter != null) docAdapter.trimMemory();
        if (sheetView != null) sheetView.trimMemory(level);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (loaded == null || loaded.error != 0 || resumeIndex > 0 || pendingReadingRow >= 0) return;
        RecentFiles.Position position;
        if (pdfView != null) position = new RecentFiles.Position(false, pdfView.getCurrentPage(), 0, 0);
        else if (docPages != null && docPages.getPageCount() > 0) {
            position = new RecentFiles.Position(false, docPages.getCurrentPage(), 0, 0);
        } else if (docList != null) {
            position = new RecentFiles.Position(true, docList.getFirstVisiblePosition(), 0, 0);
        } else if (sheetData != null) {
            position = new RecentFiles.Position(false, currentSheet, sheetView.firstVisibleRow(),
                    sheetView.firstVisibleColumn());
        } else return;
        position.save(this, uri);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        cancelled.set(true);
        sheetStop.set(true);
        filterStop.set(true);
        if (searchInput != null) searchInput.removeCallbacks(searchLater);
        searchCancel.set(true);
        if (pdfView != null) pdfView.release();
        if (docPages != null) docPages.release();
        if (docAdapter != null) docAdapter.release();
        if (loaded != null) closeLoaded(loaded);
        super.onDestroy();
    }
}
