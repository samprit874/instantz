package com.idown.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    // Graphite dark neutral ramp (unslop tokens)
    private static final int BG_DEEP = 0xFF0F0F10;
    private static final int BG_PAGE = 0xFF141415;
    private static final int BG_CARD = 0xFF19191B;
    private static final int BG_RAISED = 0xFF232325;
    private static final int LINE = 0x17EDEDED;       // ~9% hairline
    private static final int LINE_STRONG = 0x29EDEDED;// ~16% input/focus edge
    private static final int TEXT_PRIMARY = 0xFFEDEDED;
    private static final int TEXT_SECONDARY = 0xFFA1A1A6;
    private static final int TEXT_MUTED = 0xFF85858B;
    private static final int INK_ON_LIGHT = 0xFF141415;
    private static final int GREEN = 0xFF4CC38A;
    private static final int AMBER = 0xFFD99A3A;
    private static final int RED = 0xFFE5484D;

    private static final int TAB_SAVE = 0;
    private static final int TAB_SAVED = 1;
    private static final int TAB_ABOUT = 2;

    private static final String CAT_ALL = "all";
    private static final String[] CATEGORIES = {
        CAT_ALL,
        MediaResolver.KIND_REEL,
        MediaResolver.KIND_POST,
        MediaResolver.KIND_PROFILE
    };

    private static final String[] SAVED_FILTERS = {"all", "video", "photo", "profile"};

    private static final int REQ_NOTIF = 401;

    static final class ProgressState {
        int percent;
        long got;
        long total;
        boolean done;
        boolean failed;
        String error;
        Uri fileUri;
        String filename;
    }

    static final class CardProgressViews {
        LinearLayout container;
        ProgressBar bar;
        TextView label;
        TextView pct;
        Button actionBtn;
    }

    private final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final HashMap<String, Bitmap> thumbCache = new HashMap<>();
    private final HashMap<String, ProgressState> activeProgress = new HashMap<>();
    private final HashMap<String, String> itemRecordIds = new HashMap<>();
    private final HashMap<String, CardProgressViews> cardViews = new HashMap<>();
    private final HashMap<String, CardProgressViews> queueViews = new HashMap<>();

    private Typeface fontRegular;
    private Typeface fontMedium;

    private LinearLayout rootLayout;
    private LinearLayout topBar;
    private TextView headerTitle;
    private TextView headerMeta;
    private ScrollView contentScroll;
    private LinearLayout pageContainer;
    private LinearLayout bottomNav;

    private int activeTab = TAB_SAVE;
    private String activeCategory = CAT_ALL;
    private String activeSavedFilter = "all";

    private EditText urlInput;
    private ImageButton clearBtn;
    private Drawable progressBarDrawable(int fillColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2A2A2E);
        bg.setCornerRadius(dp(2));

        GradientDrawable fg = new GradientDrawable();
        fg.setColor(fillColor);
        fg.setCornerRadius(dp(2));
        ClipDrawable clip = new ClipDrawable(fg, Gravity.START, ClipDrawable.HORIZONTAL);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{bg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        return ld;
    }

    private ProgressBar makeHorizontalBar(int fillColor) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        pb.setIndeterminate(false);
        pb.setProgressDrawable(progressBarDrawable(fillColor));
        return pb;
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
            }
        }
    }

    private void addCopyrightFooter(LinearLayout parent) {
        vSpace(parent, 20);
        TextView copy = text("© 2026 Samprit", 12, TEXT_MUTED, false);
        copy.setGravity(Gravity.CENTER_HORIZONTAL);
        parent.addView(copy, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void updateProgressViews(String recordId, ProgressState st, CardProgressViews cv, boolean isQueueRow) {
        if (cv == null || st == null) return;
        if (cv.container != null) cv.container.setVisibility(View.VISIBLE);
        int fill = st.failed ? RED : (st.done ? GREEN : TEXT_PRIMARY);
        if (cv.bar != null) {
            cv.bar.setProgressDrawable(progressBarDrawable(fill));
            cv.bar.setProgress(st.done ? 100 : st.percent);
        }
        if (cv.pct != null) {
            if (st.failed) {
                cv.pct.setText("Failed");
                cv.pct.setTextColor(RED);
            } else if (st.done) {
                cv.pct.setText("100%");
                cv.pct.setTextColor(GREEN);
            } else if (st.total > 0) {
                cv.pct.setText(st.percent + "%");
                cv.pct.setTextColor(TEXT_PRIMARY);
            } else {
                cv.pct.setText("...");
                cv.pct.setTextColor(TEXT_SECONDARY);
            }
        }
        if (cv.label != null) {
            if (st.failed) {
                cv.label.setText(st.error != null ? st.error : "Download failed");
                cv.label.setTextColor(RED);
            } else if (st.done) {
                String sz = st.got > 0 ? " · " + MediaDownloader.formatBytes(st.got) : "";
                cv.label.setText("Saved" + sz);
                cv.label.setTextColor(GREEN);
            } else if (st.total > 0) {
                cv.label.setText("Downloading · " + MediaDownloader.formatBytes(st.got) + " / " + MediaDownloader.formatBytes(st.total));
                cv.label.setTextColor(TEXT_SECONDARY);
            } else {
                cv.label.setText("Downloading · " + MediaDownloader.formatBytes(st.got));
                cv.label.setTextColor(TEXT_SECONDARY);
            }
        }
        if (cv.actionBtn != null && !isQueueRow) {
            if (st.failed) {
                cv.actionBtn.setText("Retry");
                cv.actionBtn.setEnabled(true);
                cv.actionBtn.setAlpha(1f);
            } else if (st.done) {
                cv.actionBtn.setText("Open");
                cv.actionBtn.setEnabled(true);
                cv.actionBtn.setAlpha(1f);
                final Uri fUri = st.fileUri;
                final String fName = st.filename;
                cv.actionBtn.setOnClickListener(v -> openUri(fUri, fName != null && fName.endsWith(".mp4")));
            } else {
                cv.actionBtn.setText(st.total > 0 ? st.percent + "%" : "Saving");
                cv.actionBtn.setEnabled(false);
                cv.actionBtn.setAlpha(0.75f);
            }
        }
    }

    private LinearLayout iconActionButton(String iconName, String label, boolean primary) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setBackground(primary ? box(TEXT_PRIMARY, 8, 0) : box(BG_RAISED, 8, LINE_STRONG));
        b.setPadding(dp(14), 0, dp(14), 0);

        int fg = primary ? INK_ON_LIGHT : TEXT_PRIMARY;
        ImageView iv = new ImageView(this);
        Drawable d = icon(iconName, fg, 16);
        if (d != null) iv.setImageDrawable(d);
        b.addView(iv, new LinearLayout.LayoutParams(dp(16), dp(16)));
        hSpace(b, 8);

        TextView tv = text(label, 14, fg, true);
        b.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private LinearLayout findBtn;
    private TextView findBtnLabel;
    private TextView categoryHelper;
    private LinearLayout statusRow;
    private View statusDot;
    private TextView statusText;
    private ProgressBar progressBar;
    private LinearLayout resultsContainer;
    private LinearLayout queueContainer;
    private boolean queuePolling = false;
    private final Runnable queuePollRunnable = new Runnable() {
        @Override
        public void run() {
            queuePolling = false;
            if (isDestroyed() || activeTab != TAB_SAVE || queueContainer == null) return;
            renderOverviewAndQueue();
        }
    };
    private final ArrayList<TextView> categoryTabViews = new ArrayList<>();
    private final ArrayList<View> categoryTabIndicators = new ArrayList<>();

    private MediaResolver.Result lastResult;
    private String currentInputText = "";
    private int generation = 0;
    private int statusColor = TEXT_MUTED;
    private String statusMessage = "";
    private boolean loading = false;

    private int dp(float n) {
        return Math.round(getResources().getDisplayMetrics().density * n);
    }

    private int resId(String name) {
        return getResources().getIdentifier(name, "drawable", getPackageName());
    }

    private Drawable icon(String name, int tintColor, int sizeDp) {
        int id = resId(name);
        if (id == 0) return null;
        Drawable d = getDrawable(id);
        if (d == null) return null;
        d = d.mutate();
        d.setTint(tintColor);
        int s = dp(sizeDp);
        d.setBounds(0, 0, s, s);
        return d;
    }

    private GradientDrawable box(int fill, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(0.75f)), strokeColor);
        return d;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        return v;
    }

    private void vSpace(LinearLayout parent, int heightDp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private void hSpace(LinearLayout parent, int widthDp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(dp(widthDp), 1));
    }

    private TextView text(String value, float sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(medium ? fontMedium : fontRegular);
        t.setIncludeFontPadding(false);
        return t;
    }

    private Button primaryButton(String label) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(INK_ON_LIGHT);
        b.setTypeface(fontMedium);
        b.setBackground(box(TEXT_PRIMARY, 8, 0));
        b.setStateListAnimator(null);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    private Button secondaryButton(String label) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(TEXT_PRIMARY);
        b.setTypeface(fontMedium);
        b.setBackground(box(BG_RAISED, 8, LINE_STRONG));
        b.setStateListAnimator(null);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    private Button ghostButton(String label, int color) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(color);
        b.setTypeface(fontMedium);
        b.setBackground(box(0x00000000, 8, LINE));
        b.setStateListAnimator(null);
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("instantz");
        setTaskDescription(new ActivityManager.TaskDescription("instantz"));
        fontRegular = Typeface.create("sans-serif", Typeface.NORMAL);
        fontMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL);

        if (saved != null) {
            activeTab = saved.getInt("tab", TAB_SAVE);
            activeCategory = saved.getString("cat", CAT_ALL);
            currentInputText = saved.getString("url", "");
            activeSavedFilter = saved.getString("filter", "all");
        }

        buildShell();
        renderActiveTab();

        if (saved == null) {
            handleShareIntent(getIntent());
        }
    }

    private void buildShell() {
        rootLayout = column();
        rootLayout.setBackgroundColor(BG_PAGE);

        // Top app bar (56dp)
        topBar = row();
        topBar.setBackgroundColor(BG_PAGE);
        topBar.setPadding(dp(20), 0, dp(20), 0);

        ImageView logo = new ImageView(this);
        logo.setImageResource(resId("ic_logo"));
        topBar.addView(logo, new LinearLayout.LayoutParams(dp(30), dp(30)));
        hSpace(topBar, 10);

        LinearLayout titleCol = column();
        headerTitle = text("instantz", 16, TEXT_PRIMARY, true);
        titleCol.addView(headerTitle);
        vSpace(titleCol, 2);
        titleCol.addView(text("© Samprit", 11, TEXT_MUTED, false));
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        headerMeta = text("", 12, TEXT_MUTED, false);
        topBar.addView(headerMeta);
        rootLayout.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        rootLayout.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        // Scrollable content area
        contentScroll = new ScrollView(this);
        contentScroll.setBackgroundColor(BG_PAGE);
        contentScroll.setFillViewport(true);
        contentScroll.setVerticalScrollBarEnabled(false);

        pageContainer = column();
        pageContainer.setPadding(dp(20), dp(16), dp(20), dp(24));
        contentScroll.addView(pageContainer, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootLayout.addView(contentScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom navigation bar
        rootLayout.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
        bottomNav = row();
        bottomNav.setBackgroundColor(BG_DEEP);
        rootLayout.addView(bottomNav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        // Safe-area insets handling (Android 15 edge-to-edge ready)
        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            rootLayout.setPadding(0, top, 0, 0);
            bottomNav.setPadding(0, 0, 0, bottom);
            ViewGroup.LayoutParams navLp = bottomNav.getLayoutParams();
            navLp.height = dp(64) + bottom;
            bottomNav.setLayoutParams(navLp);
            return insets;
        });

        setContentView(rootLayout);
    }

    private void renderBottomNav() {
        bottomNav.removeAllViews();
        int savedCount = DownloadStore.load(this).size();
        String savedLabel = savedCount > 0 ? "Saved (" + savedCount + ")" : "Saved";

        addNavTab(TAB_SAVE, "Save", "ic_download");
        addNavTab(TAB_SAVED, savedLabel, "ic_folder");
        addNavTab(TAB_ABOUT, "About", "ic_info");

        headerMeta.setText(savedCount > 0 ? savedCount + " saved" : "Public links");
    }

    private void addNavTab(int tab, String title, String iconName) {
        boolean selected = activeTab == tab;
        int color = selected ? TEXT_PRIMARY : TEXT_MUTED;

        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(8), dp(10), dp(8), dp(10));
        item.setClickable(true);
        item.setFocusable(true);

        ImageView iv = new ImageView(this);
        Drawable d = icon(iconName, color, 20);
        if (d != null) iv.setImageDrawable(d);
        item.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
        vSpace(item, 4);

        TextView tv = text(title, 12, color, selected);
        tv.setGravity(Gravity.CENTER);
        item.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        item.setOnClickListener(v -> {
            if (activeTab == tab) {
                contentScroll.smoothScrollTo(0, 0);
                return;
            }
            activeTab = tab;
            hideKeyboard();
            renderActiveTab();
            contentScroll.scrollTo(0, 0);
        });
        bottomNav.addView(item, new LinearLayout.LayoutParams(0, dp(64), 1f));
    }

    private void renderActiveTab() {
        pageContainer.removeAllViews();
        renderBottomNav();
        if (activeTab == TAB_SAVE) {
            headerTitle.setText("instantz");
            renderSaveTab();
        } else if (activeTab == TAB_SAVED) {
            headerTitle.setText("Saved");
            renderSavedTab();
        } else {
            headerTitle.setText("About");
            renderAboutTab();
        }
    }

    // -------------------------------------------------------------------------
    // SAVE TAB
    // -------------------------------------------------------------------------
    private void renderSaveTab() {
        // Horizontal category selector tabs
        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout catBar = row();
        categoryTabViews.clear();
        categoryTabIndicators.clear();

        for (String cat : CATEGORIES) {
            LinearLayout tab = column();
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setPadding(dp(12), dp(10), dp(12), 0);
            tab.setClickable(true);
            tab.setFocusable(true);

            boolean isActive = cat.equals(activeCategory);
            TextView tv = text(categoryLabel(cat), 14, isActive ? TEXT_PRIMARY : TEXT_MUTED, isActive);
            tv.setSingleLine(true);
            tab.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            vSpace(tab, 8);

            View indicator = new View(this);
            indicator.setBackground(box(isActive ? TEXT_PRIMARY : 0x00000000, 1, 0));
            tab.addView(indicator, new LinearLayout.LayoutParams(dp(24), dp(2)));

            categoryTabViews.add(tv);
            categoryTabIndicators.add(indicator);
            tab.setOnClickListener(v -> selectCategory(cat, false));
            catBar.addView(tab, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        catScroll.addView(catBar, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pageContainer.addView(catScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pageContainer.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));

        vSpace(pageContainer, 20);

        // Quiet title + subtitle
        TextView heading = text("Download public media", 24, TEXT_PRIMARY, true);
        pageContainer.addView(heading);
        vSpace(pageContainer, 6);
        categoryHelper = text(categoryDescription(activeCategory), 14, TEXT_SECONDARY, false);
        categoryHelper.setLineSpacing(dp(2), 1f);
        pageContainer.addView(categoryHelper);

        vSpace(pageContainer, 20);

        // Main input card
        LinearLayout card = column();
        card.setBackground(box(BG_CARD, 16, LINE));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        pageContainer.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView inputLabel = text("Instagram link", 13, TEXT_SECONDARY, true);
        card.addView(inputLabel);
        vSpace(card, 8);

        // Input box with inline clear button
        FrameLayout inputWrap = new FrameLayout(this);
        inputWrap.setBackground(box(BG_RAISED, 8, LINE_STRONG));
        card.addView(inputWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        urlInput = new EditText(this);
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setTextColor(TEXT_PRIMARY);
        urlInput.setHintTextColor(TEXT_MUTED);
        urlInput.setHint(categoryHint(activeCategory));
        urlInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        urlInput.setTypeface(fontRegular);
        urlInput.setBackground(null);
        urlInput.setPadding(dp(12), 0, dp(44), 0);
        urlInput.setText(currentInputText);
        urlInput.setSelection(0);
        inputWrap.addView(urlInput, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        clearBtn = new ImageButton(this);
        clearBtn.setBackground(null);
        clearBtn.setImageDrawable(icon("ic_close", TEXT_MUTED, 16));
        clearBtn.setContentDescription("Clear link");
        clearBtn.setVisibility(currentInputText.isEmpty() ? View.GONE : View.VISIBLE);
        clearBtn.setOnClickListener(v -> {
            urlInput.setText("");
            currentInputText = "";
            lastResult = null;
            statusMessage = "";
            resultsContainer.removeAllViews();
            updateStatusUi();
        });
        FrameLayout.LayoutParams clearLp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.END | Gravity.CENTER_VERTICAL);
        clearLp.rightMargin = dp(4);
        inputWrap.addView(clearBtn, clearLp);

        urlInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentInputText = s.toString();
                clearBtn.setVisibility(currentInputText.isEmpty() ? View.GONE : View.VISIBLE);
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        vSpace(card, 12);

        // Button row: Paste (secondary) + Find media (primary)
        LinearLayout actions = row();
        LinearLayout pasteBtn = iconActionButton("ic_paste", "Paste", false);
        pasteBtn.setOnClickListener(v -> pasteFromClipboard());
        actions.addView(pasteBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));

        hSpace(actions, 8);

        findBtn = iconActionButton("ic_download", loading ? "Checking" : "Find media", true);
        findBtnLabel = (TextView) findBtn.getChildAt(2);
        findBtn.setEnabled(!loading);
        findBtn.setAlpha(loading ? 0.6f : 1f);
        findBtn.setOnClickListener(v -> resolveCurrentLink());
        actions.addView(findBtn, new LinearLayout.LayoutParams(0, dp(44), 1.45f));

        card.addView(actions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        // Status row
        statusRow = row();
        statusRow.setPadding(0, dp(12), 0, 0);
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        progressBar.setIndeterminate(true);
        statusRow.addView(progressBar, new LinearLayout.LayoutParams(dp(16), dp(16)));
        statusDot = new View(this);
        statusRow.addView(statusDot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        hSpace(statusRow, 8);
        statusText = text("", 13, TEXT_SECONDARY, false);
        statusText.setLineSpacing(dp(2), 1f);
        statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusRow.addView(statusText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(statusRow);
        updateStatusUi();

        // Results container
        resultsContainer = column();
        pageContainer.addView(resultsContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (lastResult != null) {
            renderResult(lastResult);
        }

        // Minimal 2-number summary + live download queue
        queueContainer = column();
        pageContainer.addView(queueContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        renderOverviewAndQueue();

        vSpace(pageContainer, 16);
        TextView footnote = text("Public links only. Share directly from Instagram to open here automatically", 12, TEXT_MUTED, false);
        footnote.setLineSpacing(dp(2), 1f);
        pageContainer.addView(footnote);
        addCopyrightFooter(pageContainer);
    }

    private void renderOverviewAndQueue() {
        if (queueContainer == null) return;
        stopQueuePolling();
        queueViews.clear();
        queueContainer.removeAllViews();

        ArrayList<DownloadStore.Record> all = DownloadStore.load(this);
        int videoCount = 0;
        int photoCount = 0;
        for (DownloadStore.Record r : all) {
            if (r.video) videoCount++;
            else photoCount++;
        }

        vSpace(queueContainer, 20);

        // Minimal 2-number summary (numbers only, hairline surface cards)
        LinearLayout stats = row();
        stats.addView(buildStatCard("Videos saved", videoCount, "video"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hSpace(stats, 12);
        stats.addView(buildStatCard("Photos saved", photoCount, "photo"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        queueContainer.addView(stats);

        vSpace(queueContainer, 20);

        // Live download queue header
        LinearLayout header = row();
        header.addView(text("Download queue", 15, TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!all.isEmpty()) {
            TextView viewAll = text("View all", 13, TEXT_SECONDARY, true);
            viewAll.setPadding(dp(4), dp(4), 0, dp(4));
            viewAll.setOnClickListener(v -> {
                activeSavedFilter = "all";
                activeTab = TAB_SAVED;
                renderActiveTab();
            });
            header.addView(viewAll);
        }
        queueContainer.addView(header);
        vSpace(queueContainer, 10);

        if (all.isEmpty()) {
            LinearLayout empty = column();
            empty.setBackground(box(BG_CARD, 12, LINE));
            empty.setPadding(dp(16), dp(20), dp(16), dp(20));
            empty.addView(text("No downloads yet", 14, TEXT_SECONDARY, true));
            vSpace(empty, 4);
            empty.addView(text("Active and recent downloads appear here with live status", 12, TEXT_MUTED, false));
            queueContainer.addView(empty);
            return;
        }

        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        LinearLayout card = column();
        card.setBackground(box(BG_CARD, 12, LINE));
        int limit = Math.min(4, all.size());
        boolean hasLegacyActive = false;

        for (int i = 0; i < limit; i++) {
            final DownloadStore.Record rec = all.get(i);
            ProgressState mem = activeProgress.get(rec.id);
            String state;
            if (mem != null) {
                state = mem.failed ? "Failed" : (mem.done ? "Saved" : (mem.total > 0 ? "Downloading " + mem.percent + "%" : "Downloading"));
            } else if ("saved".equals(rec.state)) {
                state = "Saved";
            } else if ("failed".equals(rec.state)) {
                state = "Failed";
            } else if (rec.downloadId >= 0) {
                state = queryDownloadStateWithProgress(dm, rec.downloadId);
                if (state.startsWith("Downloading") || "Pending".equals(state)) hasLegacyActive = true;
            } else {
                state = "Saved";
            }

            int dotColor = "Saved".equals(state) ? GREEN : ("Failed".equals(state) ? RED : AMBER);
            LinearLayout wrap = column();
            wrap.setPadding(dp(16), dp(12), dp(16), dp(12));

            LinearLayout rowView = row();
            View dot = new View(this);
            dot.setBackground(box(dotColor, 4, 0));
            rowView.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            hSpace(rowView, 10);

            LinearLayout info = column();
            TextView titleTv = text(rec.title, 14, TEXT_PRIMARY, true);
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(titleTv);
            vSpace(info, 2);

            TextView metaTv = text(state, 12, dotColor == GREEN ? TEXT_MUTED : dotColor, false);
            metaTv.setSingleLine(true);
            info.addView(metaTv);
            rowView.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            hSpace(rowView, 8);
            if ("Saved".equals(state)) {
                Button openBtn = ghostButton("Open", TEXT_SECONDARY);
                openBtn.setOnClickListener(v -> openDownload(dm, rec));
                rowView.addView(openBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
            } else if ("Failed".equals(state) && rec.sourceUrl != null && !rec.sourceUrl.isEmpty()) {
                Button retryBtn = ghostButton("Retry", RED);
                retryBtn.setOnClickListener(v -> {
                    currentInputText = rec.sourceUrl;
                    if (urlInput != null) {
                        urlInput.setText(currentInputText);
                        urlInput.setSelection(0);
                    }
                    resolveCurrentLink();
                });
                rowView.addView(retryBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
            }
            wrap.addView(rowView);

            // Thin live progress bar for active streaming downloads in queue
            if (mem != null && !mem.done && !mem.failed) {
                LinearLayout progWrap = column();
                vSpace(progWrap, 8);
                LinearLayout pRow = row();
                ProgressBar pb = makeHorizontalBar(TEXT_PRIMARY);
                pb.setProgress(mem.percent);
                pRow.addView(pb, new LinearLayout.LayoutParams(0, dp(4), 1f));
                hSpace(pRow, 8);
                TextView pctTv = text(mem.total > 0 ? mem.percent + "%" : "...", 12, TEXT_PRIMARY, true);
                pctTv.setFontFeatureSettings("tnum");
                pRow.addView(pctTv);
                progWrap.addView(pRow);
                wrap.addView(progWrap);

                CardProgressViews cv = new CardProgressViews();
                cv.container = progWrap;
                cv.bar = pb;
                cv.label = metaTv;
                cv.pct = pctTv;
                queueViews.put(rec.id, cv);
            }

            card.addView(wrap);
            if (i < limit - 1) {
                card.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
            }
        }
        queueContainer.addView(card);

        if (hasLegacyActive && activeTab == TAB_SAVE) {
            startQueuePolling();
        }
    }

    private LinearLayout buildStatCard(String label, int count, String targetFilter) {
        LinearLayout c = column();
        c.setBackground(box(BG_CARD, 12, LINE));
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setClickable(true);
        c.setFocusable(true);
        TextView num = text(String.valueOf(count), 28, TEXT_PRIMARY, true);
        num.setFontFeatureSettings("tnum");
        c.addView(num);
        vSpace(c, 4);
        c.addView(text(label, 12, TEXT_MUTED, false));
        c.setOnClickListener(v -> {
            activeSavedFilter = targetFilter;
            activeTab = TAB_SAVED;
            renderActiveTab();
        });
        return c;
    }

    private void startQueuePolling() {
        if (queuePolling) return;
        queuePolling = true;
        uiHandler.postDelayed(queuePollRunnable, 1500);
    }

    private void stopQueuePolling() {
        queuePolling = false;
        uiHandler.removeCallbacks(queuePollRunnable);
    }

    private String queryDownloadStateWithProgress(DownloadManager dm, long downloadId) {
        if (dm == null || downloadId < 0) return "Queued";
        Cursor c = null;
        try {
            DownloadManager.Query q = new DownloadManager.Query().setFilterById(downloadId);
            c = dm.query(q);
            if (c != null && c.moveToFirst()) {
                int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status == DownloadManager.STATUS_SUCCESSFUL) return "Saved";
                if (status == DownloadManager.STATUS_FAILED) return "Failed";
                if (status == DownloadManager.STATUS_RUNNING) {
                    long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    long got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    if (total > 0 && got >= 0) {
                        int pct = (int) Math.min(100, (got * 100L) / total);
                        return "Downloading " + pct + "%";
                    }
                    return "Downloading";
                }
                return "Pending";
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "Saved";
    }

    private void selectCategory(String cat, boolean focusAndScroll) {
        activeCategory = cat;
        if (activeTab != TAB_SAVE) {
            activeTab = TAB_SAVE;
            renderActiveTab();
        } else {
            for (int i = 0; i < CATEGORIES.length; i++) {
                boolean isActive = CATEGORIES[i].equals(cat);
                if (i < categoryTabViews.size()) {
                    categoryTabViews.get(i).setTextColor(isActive ? TEXT_PRIMARY : TEXT_MUTED);
                    categoryTabViews.get(i).setTypeface(isActive ? fontMedium : fontRegular);
                    categoryTabIndicators.get(i).setBackground(box(isActive ? TEXT_PRIMARY : 0x00000000, 1, 0));
                }
            }
            if (categoryHelper != null) categoryHelper.setText(categoryDescription(cat));
            if (urlInput != null) urlInput.setHint(categoryHint(cat));
        }
        if (focusAndScroll && urlInput != null) {
            contentScroll.smoothScrollTo(0, 0);
            urlInput.requestFocus();
            showKeyboard(urlInput);
        }
    }

    private String categoryLabel(String cat) {
        switch (cat) {
            case MediaResolver.KIND_REEL: return "Reels";
            case MediaResolver.KIND_POST: return "Posts";
            case MediaResolver.KIND_PROFILE: return "Profiles";
            default: return "All";
        }
    }

    private String categoryHint(String cat) {
        switch (cat) {
            case MediaResolver.KIND_REEL: return "https://instagram.com/reel/...";
            case MediaResolver.KIND_POST: return "https://instagram.com/p/...";
            case MediaResolver.KIND_PROFILE: return "https://instagram.com/username/";
            default: return "https://instagram.com/reel/...";
        }
    }

    private String categoryDescription(String cat) {
        switch (cat) {
            case MediaResolver.KIND_REEL:
                return "Paste a public reel URL to fetch its MP4 video via embed metadata";
            case MediaResolver.KIND_POST:
                return "Paste a post URL to save single photos, videos or every carousel slide";
            case MediaResolver.KIND_PROFILE:
                return "Paste a profile link to view bio, stats and save the profile photo";
            default:
                return "Paste a reel, post or profile URL to save it to Downloads";
        }
    }

    private void updateStatusUi() {
        if (statusRow == null) return;
        if (!loading && (statusMessage == null || statusMessage.isEmpty())) {
            statusRow.setVisibility(View.GONE);
            return;
        }
        statusRow.setVisibility(View.VISIBLE);
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        statusDot.setVisibility(loading ? View.GONE : View.VISIBLE);
        statusDot.setBackground(box(statusColor, 4, 0));
        statusText.setText(statusMessage);
        statusText.setTextColor(statusColor == RED || statusColor == AMBER ? statusColor : TEXT_SECONDARY);
    }

    private void setStatus(String msg, int color, boolean isLoading) {
        statusMessage = msg;
        statusColor = color;
        loading = isLoading;
        if (findBtn != null) {
            findBtn.setEnabled(!isLoading);
            findBtn.setAlpha(isLoading ? 0.6f : 1f);
        }
        if (findBtnLabel != null) {
            findBtnLabel.setText(isLoading ? "Checking" : "Find media");
        }
        updateStatusUi();
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = cm == null ? null : cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            setStatus("Clipboard is empty", AMBER, false);
            return;
        }
        CharSequence raw = clip.getItemAt(0).coerceToText(this);
        String text = raw == null ? "" : raw.toString().trim();
        if (text.isEmpty()) {
            setStatus("Clipboard is empty", AMBER, false);
            return;
        }
        currentInputText = text;
        if (urlInput != null) {
            urlInput.setText(text);
            urlInput.setSelection(text.length());
        }
        setStatus("Link pasted. Tap Find media", TEXT_MUTED, false);
    }

    private void handleShareIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (shared == null || shared.trim().isEmpty()) return;
        currentInputText = shared.trim();
        activeTab = TAB_SAVE;
        renderActiveTab();
        resolveCurrentLink();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    private void resolveCurrentLink() {
        String value = urlInput != null ? urlInput.getText().toString().trim() : currentInputText.trim();
        currentInputText = value;
        final MediaResolver.ParsedLink parsed;
        try {
            parsed = MediaResolver.parseLink(value);
        } catch (Exception e) {
            setStatus(e.getMessage(), RED, false);
            return;
        }

        // Keep category selector aligned with the actual pasted link (stories map to Profiles)
        String targetCat = MediaResolver.KIND_STORY.equals(parsed.kind) ? MediaResolver.KIND_PROFILE : parsed.kind;
        if (!CAT_ALL.equals(activeCategory) && !activeCategory.equals(targetCat)) {
            selectCategory(targetCat, false);
        }

        hideKeyboard();
        int current = ++generation;
        lastResult = null;
        if (resultsContainer != null) resultsContainer.removeAllViews();
        setStatus("Fetching public " + parsed.kind + " metadata", TEXT_SECONDARY, true);

        worker.execute(() -> {
            try {
                MediaResolver.Result res = MediaResolver.resolve(value);
                runOnUiThread(() -> {
                    if (current != generation || isDestroyed()) return;
                    lastResult = res;
                    if (res.items.isEmpty()) {
                        String msg = MediaResolver.KIND_STORY.equals(parsed.kind)
                            ? "Stories require sign-in on Instagram and cannot be fetched publicly"
                            : "Instagram withheld this post publicly (it may be private, login-gated, restricted, or have embedding disabled)";
                        setStatus(msg, AMBER, false);
                        return;
                    }
                    if (res.thumbnailOnly) {
                        setStatus("Video not exposed publicly. Only the cover image is available", AMBER, false);
                    } else {
                        String summary = describeResult(res);
                        setStatus(summary, GREEN, false);
                    }
                    if (activeTab == TAB_SAVE && resultsContainer != null) {
                        renderResult(res);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (current != generation || isDestroyed()) return;
                    String msg = e instanceof java.io.IOException
                        ? "Could not reach Instagram. Check your connection"
                        : e.getMessage();
                    setStatus(msg == null ? "Could not resolve this link" : msg, RED, false);
                });
            }
        });
    }

    private String describeResult(MediaResolver.Result res) {
        int videos = 0;
        int images = 0;
        for (MediaResolver.Item item : res.items) {
            if (item.video) videos++;
            else images++;
        }
        if (MediaResolver.KIND_PROFILE.equals(res.kind)) return "Profile photo ready";
        if (res.items.size() == 1 && videos == 1) {
            return res.durationSeconds > 0
                ? String.format(Locale.US, "Video ready · %ds", Math.round(res.durationSeconds))
                : "Video ready";
        }
        if (res.items.size() == 1) return "Photo ready";
        if (videos > 0 && images > 0) return res.items.size() + " items ready (" + videos + " video, " + images + " photo)";
        if (videos > 0) return videos + " videos ready";
        return images + " photos ready";
    }

    private LinearLayout buildProfileStat(String value, String label) {
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView num = text(value != null && !value.isEmpty() ? value : "—", 18, TEXT_PRIMARY, true);
        num.setFontFeatureSettings("tnum");
        col.addView(num, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vSpace(col, 2);
        col.addView(text(label, 12, TEXT_MUTED, false), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private void renderProfileResult(MediaResolver.Result res) {
        MediaResolver.ProfileInfo info = res.profile;
        String username = res.ownerUsername != null ? res.ownerUsername : "profile";
        String displayName = (info != null && info.fullName != null && !info.fullName.isEmpty()) ? info.fullName : username;

        // Profile overview card
        LinearLayout card = column();
        card.setBackground(box(BG_CARD, 16, LINE));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        // Header: Avatar + Name/@username + tag
        LinearLayout top = row();
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(box(BG_RAISED, 32, LINE));
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        top.addView(avatar, new LinearLayout.LayoutParams(dp(64), dp(64)));
        if (!res.items.isEmpty()) {
            loadThumbnail(res.items.get(0).url, avatar);
        }

        hSpace(top, 14);
        LinearLayout nameCol = column();
        TextView fullTv = text(displayName, 17, TEXT_PRIMARY, true);
        fullTv.setSingleLine(true);
        fullTv.setEllipsize(TextUtils.TruncateAt.END);
        nameCol.addView(fullTv);
        vSpace(nameCol, 3);
        TextView handleTv = text("@" + username, 13, TEXT_MUTED, false);
        handleTv.setSingleLine(true);
        nameCol.addView(handleTv);
        top.addView(nameCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(text("Profile", 12, TEXT_MUTED, false));
        card.addView(top);

        // Aligned 3-column stats row (Posts · Followers · Following)
        if (info != null && (info.postsCount != null || info.followers != null || info.following != null)) {
            vSpace(card, 16);
            card.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
            vSpace(card, 14);
            LinearLayout stats = row();
            stats.addView(buildProfileStat(info.postsCount, "Posts"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            stats.addView(divider(), new LinearLayout.LayoutParams(Math.max(1, dp(0.75f)), dp(28)));
            stats.addView(buildProfileStat(info.followers, "Followers"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            stats.addView(divider(), new LinearLayout.LayoutParams(Math.max(1, dp(0.75f)), dp(28)));
            stats.addView(buildProfileStat(info.following, "Following"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(stats);
            vSpace(card, 14);
            card.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
        }

        // Bio
        if (info != null && info.bio != null && !info.bio.isEmpty()) {
            vSpace(card, 14);
            TextView bioTv = text(info.bio, 13, TEXT_SECONDARY, false);
            bioTv.setLineSpacing(dp(3), 1f);
            card.addView(bioTv);
        }

        // Profile photo download action + live progress bar
        if (!res.items.isEmpty()) {
            final MediaResolver.Item avatarItem = res.items.get(0);
            vSpace(card, 16);

            LinearLayout progBlock = column();
            progBlock.setVisibility(View.GONE);
            vSpace(progBlock, 10);
            LinearLayout progMeta = row();
            TextView progLabel = text("Starting...", 12, TEXT_SECONDARY, false);
            progMeta.addView(progLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView progPct = text("0%", 12, TEXT_PRIMARY, true);
            progPct.setFontFeatureSettings("tnum");
            progMeta.addView(progPct);
            progBlock.addView(progMeta);
            vSpace(progBlock, 6);
            ProgressBar progBar = makeHorizontalBar(TEXT_PRIMARY);
            progBlock.addView(progBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

            Button dlBtn = primaryButton("Download profile photo");
            final CardProgressViews cv = new CardProgressViews();
            cv.container = progBlock;
            cv.bar = progBar;
            cv.label = progLabel;
            cv.pct = progPct;
            cv.actionBtn = dlBtn;
            dlBtn.setOnClickListener(v -> {
                String recId = startDownload(res, avatarItem, 1, false, cv);
                if (recId != null) {
                    itemRecordIds.put(avatarItem.url, recId);
                    cardViews.put(recId, cv);
                    renderBottomNav();
                }
            });
            card.addView(dlBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
            card.addView(progBlock);

            String existingRec = itemRecordIds.get(avatarItem.url);
            if (existingRec != null && activeProgress.containsKey(existingRec)) {
                cardViews.put(existingRec, cv);
                updateProgressViews(existingRec, activeProgress.get(existingRec), cv, false);
            }
        }
        resultsContainer.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void renderResult(MediaResolver.Result res) {
        resultsContainer.removeAllViews();
        cardViews.clear();
        vSpace(resultsContainer, 16);

        if (MediaResolver.KIND_PROFILE.equals(res.kind)) {
            renderProfileResult(res);
            return;
        }
        // Header card with owner, caption, and Download all button for carousels
        LinearLayout metaCard = column();
        metaCard.setBackground(box(BG_CARD, 16, LINE));
        metaCard.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout headerRow = row();
        View dot = new View(this);
        dot.setBackground(box(res.thumbnailOnly ? AMBER : GREEN, 4, 0));
        headerRow.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        hSpace(headerRow, 8);

        String who = res.ownerUsername != null ? "@" + res.ownerUsername : categoryLabel(res.kind);
        TextView whoTv = text(who, 14, TEXT_PRIMARY, true);
        headerRow.addView(whoTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String sourceTag = "embed".equals(res.source) ? "Embed" : "Public page";
        headerRow.addView(text(sourceTag, 12, TEXT_MUTED, false));
        metaCard.addView(headerRow);

        if (res.caption != null && !res.caption.isEmpty()) {
            vSpace(metaCard, 8);
            TextView capTv = text(res.caption, 13, TEXT_SECONDARY, false);
            capTv.setMaxLines(2);
            capTv.setEllipsize(TextUtils.TruncateAt.END);
            capTv.setLineSpacing(dp(2), 1f);
            metaCard.addView(capTv);
        }

        if (res.items.size() > 1) {
            vSpace(metaCard, 12);
            Button allBtn = primaryButton("Download all (" + res.items.size() + ")");
            allBtn.setOnClickListener(v -> {
                for (int i = 0; i < res.items.size(); i++) {
                    startDownload(res, res.items.get(i), i + 1, false, null);
                }
                allBtn.setText("Downloading " + res.items.size());
                allBtn.setEnabled(false);
                allBtn.setAlpha(0.75f);
                renderBottomNav();
            });
            metaCard.addView(allBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        }

        for (int i = 0; i < res.items.size(); i++) {
            final int index = i + 1;
            final MediaResolver.Item item = res.items.get(i);
            vSpace(metaCard, 12);
            metaCard.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
            vSpace(metaCard, 12);

            LinearLayout itemWrap = column();
            LinearLayout itemRow = row();
            // Rounded thumbnail
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(box(BG_RAISED, 8, LINE));
            thumb.setClipToOutline(true);
            thumb.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            itemRow.addView(thumb, new LinearLayout.LayoutParams(dp(64), dp(80)));
            loadThumbnail(item.thumbnailUrl != null ? item.thumbnailUrl : (item.video ? null : item.url), thumb);

            hSpace(itemRow, 12);

            LinearLayout infoCol = column();
            String typeLabel;
            if (res.thumbnailOnly) typeLabel = "Cover image";
            else if (item.video) typeLabel = "Video " + (res.items.size() > 1 ? index : "MP4");
            else if (MediaResolver.KIND_PROFILE.equals(res.kind)) typeLabel = "Profile photo";
            else typeLabel = "Photo " + (res.items.size() > 1 ? index : "JPG");
            infoCol.addView(text(typeLabel, 14, TEXT_PRIMARY, true));
            vSpace(infoCol, 4);

            StringBuilder meta = new StringBuilder();
            meta.append(item.video ? "MP4" : "JPG");
            if (item.width > 0 && item.height > 0) {
                meta.append(" · ").append(item.width).append("×").append(item.height);
            }
            if (item.video && res.durationSeconds > 0 && res.items.size() == 1) {
                meta.append(" · ").append(Math.round(res.durationSeconds)).append("s");
            }
            infoCol.addView(text(meta.toString(), 12, TEXT_MUTED, false));
            vSpace(infoCol, 10);

            // Live progress bar block (hidden until user starts downloading)
            LinearLayout progBlock = column();
            progBlock.setVisibility(View.GONE);
            vSpace(progBlock, 12);
            LinearLayout progMeta = row();
            TextView progLabel = text("Starting...", 12, TEXT_SECONDARY, false);
            progMeta.addView(progLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView progPct = text("0%", 12, TEXT_PRIMARY, true);
            progPct.setFontFeatureSettings("tnum");
            progMeta.addView(progPct);
            progBlock.addView(progMeta);
            vSpace(progBlock, 6);
            ProgressBar progBar = makeHorizontalBar(TEXT_PRIMARY);
            progBlock.addView(progBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

            LinearLayout btnRow = row();
            String cta = res.thumbnailOnly ? "Save cover" : (item.video ? "Download video" : "Download photo");
            Button dlBtn = res.items.size() == 1 ? primaryButton(cta) : secondaryButton(cta);

            final CardProgressViews mainCv = new CardProgressViews();
            mainCv.container = progBlock;
            mainCv.bar = progBar;
            mainCv.label = progLabel;
            mainCv.pct = progPct;
            mainCv.actionBtn = dlBtn;

            dlBtn.setOnClickListener(v -> {
                String recId = startDownload(res, item, index, res.thumbnailOnly, mainCv);
                if (recId != null) {
                    itemRecordIds.put(item.url, recId);
                    cardViews.put(recId, mainCv);
                    renderBottomNav();
                }
            });
            btnRow.addView(dlBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));

            // Optional separate Cover button when a video ALSO has a thumbnail
            if (item.video && item.thumbnailUrl != null && MediaResolver.mediaHost(item.thumbnailUrl)) {
                hSpace(btnRow, 8);
                Button coverBtn = ghostButton("Cover", TEXT_SECONDARY);
                final CardProgressViews coverCv = new CardProgressViews();
                coverCv.container = progBlock;
                coverCv.bar = progBar;
                coverCv.label = progLabel;
                coverCv.pct = progPct;
                coverCv.actionBtn = coverBtn;
                coverBtn.setOnClickListener(v -> {
                    MediaResolver.Item cover = new MediaResolver.Item(item.thumbnailUrl, item.thumbnailUrl, false, item.width, item.height);
                    String recId = startDownload(res, cover, index, true, coverCv);
                    if (recId != null) {
                        itemRecordIds.put(cover.url, recId);
                        cardViews.put(recId, coverCv);
                        renderBottomNav();
                    }
                });
                btnRow.addView(coverBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
            }

            // Rebind active progress state across tab switches
            String existingRec = itemRecordIds.get(item.url);
            if (existingRec != null && activeProgress.containsKey(existingRec)) {
                cardViews.put(existingRec, mainCv);
                updateProgressViews(existingRec, activeProgress.get(existingRec), mainCv, false);
            }

            infoCol.addView(btnRow);
            itemRow.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            itemWrap.addView(itemRow);
            itemWrap.addView(progBlock);
            metaCard.addView(itemWrap);
        }

        resultsContainer.addView(metaCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void loadThumbnail(String url, ImageView target) {
        if (url == null || !MediaResolver.mediaHost(url)) return;
        Bitmap cached = thumbCache.get(url);
        if (cached != null) {
            target.setImageBitmap(cached);
            return;
        }
        target.setTag(url);
        worker.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent", "instantz/2.1 (personal media viewer)");
                if (conn.getResponseCode() != 200) return;
                try (InputStream in = conn.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp == null) return;
                    if (thumbCache.size() > 24) thumbCache.clear();
                    thumbCache.put(url, bmp);
                    runOnUiThread(() -> {
                        if (!isDestroyed() && url.equals(target.getTag())) {
                            target.setImageBitmap(bmp);
                        }
                    });
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private String startDownload(MediaResolver.Result res, MediaResolver.Item item, int index, boolean isCover, CardProgressViews cv) {
        try {
            requestNotificationPermissionIfNeeded();
            String file = MediaDownloader.shortFilename(res.kind, res.ownerUsername, index, res.items.size(), isCover, item.video);
            String title = MediaDownloader.shortTitle(res.kind, res.ownerUsername, index, res.items.size(), isCover, item.video);
            String recId = UUID.randomUUID().toString();

            DownloadStore.add(this, new DownloadStore.Record(
                recId,
                res.kind,
                title,
                file,
                res.sourceUrl != null ? res.sourceUrl : currentInputText,
                item.video,
                System.currentTimeMillis(),
                -1,
                "",
                "downloading"
            ));

            ProgressState st = new ProgressState();
            st.percent = 0;
            st.total = -1;
            st.filename = file;
            activeProgress.put(recId, st);
            if (cv != null) updateProgressViews(recId, st, cv, false);

            setStatus("Downloading " + file, TEXT_SECONDARY, false);
            if (activeTab == TAB_SAVE) renderOverviewAndQueue();

            MediaDownloader.start(this, recId, item.url, title, file, item.video, new MediaDownloader.Listener() {
                @Override
                public void onProgress(String id, int percent, long bytesGot, long bytesTotal) {
                    ProgressState cur = activeProgress.get(id);
                    if (cur == null) return;
                    cur.percent = percent;
                    cur.got = bytesGot;
                    cur.total = bytesTotal;
                    if (isDestroyed()) return;
                    updateProgressViews(id, cur, cardViews.get(id), false);
                    updateProgressViews(id, cur, queueViews.get(id), true);
                }

                @Override
                public void onComplete(String id, String filename, Uri fileUri) {
                    ProgressState cur = activeProgress.get(id);
                    if (cur != null) {
                        cur.percent = 100;
                        cur.done = true;
                        cur.fileUri = fileUri;
                        cur.filename = filename;
                    }
                    if (isDestroyed()) return;
                    setStatus("Saved " + filename, GREEN, false);
                    updateProgressViews(id, cur, cardViews.get(id), false);
                    renderBottomNav();
                    if (activeTab == TAB_SAVE) renderOverviewAndQueue();
                    else if (activeTab == TAB_SAVED) renderActiveTab();
                }

                @Override
                public void onError(String id, String message) {
                    ProgressState cur = activeProgress.get(id);
                    if (cur != null) {
                        cur.failed = true;
                        cur.error = message;
                    }
                    if (isDestroyed()) return;
                    setStatus("Download failed: " + message, RED, false);
                    updateProgressViews(id, cur, cardViews.get(id), false);
                    if (activeTab == TAB_SAVE) renderOverviewAndQueue();
                }
            });
            return recId;
        } catch (Exception e) {
            setStatus("Could not start download: " + e.getMessage(), RED, false);
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // SAVED TAB
    // -------------------------------------------------------------------------
    private void renderSavedTab() {
        ArrayList<DownloadStore.Record> all = DownloadStore.load(this);

        // Filter chips + Clear all
        LinearLayout topRow = row();
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipBar = row();

        for (String filter : SAVED_FILTERS) {
            boolean active = filter.equals(activeSavedFilter);
            TextView chip = text(savedFilterLabel(filter), 13, active ? INK_ON_LIGHT : TEXT_SECONDARY, active);
            chip.setBackground(box(active ? TEXT_PRIMARY : BG_RAISED, 8, active ? 0 : LINE));
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setOnClickListener(v -> {
                activeSavedFilter = filter;
                renderActiveTab();
            });
            chipBar.addView(chip);
            hSpace(chipBar, 8);
        }
        chipScroll.addView(chipBar);
        topRow.addView(chipScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!all.isEmpty()) {
            hSpace(topRow, 8);
            Button clearAll = ghostButton("Clear", TEXT_MUTED);
            clearAll.setOnClickListener(v -> confirmClearHistory());
            topRow.addView(clearAll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        }
        pageContainer.addView(topRow);
        vSpace(pageContainer, 16);

        ArrayList<DownloadStore.Record> filtered = new ArrayList<>();
        for (DownloadStore.Record r : all) {
            if ("all".equals(activeSavedFilter)) filtered.add(r);
            else if ("video".equals(activeSavedFilter) && r.video) filtered.add(r);
            else if ("photo".equals(activeSavedFilter) && !r.video && !MediaResolver.KIND_PROFILE.equals(r.kind)) filtered.add(r);
            else if ("profile".equals(activeSavedFilter) && MediaResolver.KIND_PROFILE.equals(r.kind)) filtered.add(r);
        }

        if (filtered.isEmpty()) {
            LinearLayout empty = column();
            empty.setBackground(box(BG_CARD, 16, LINE));
            empty.setPadding(dp(20), dp(28), dp(20), dp(28));
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(icon("ic_folder", TEXT_MUTED, 28));
            empty.addView(iv, new LinearLayout.LayoutParams(dp(28), dp(28)));
            vSpace(empty, 12);
            empty.addView(text(all.isEmpty() ? "No saved items yet" : "No items match this filter", 15, TEXT_PRIMARY, true));
            vSpace(empty, 6);
            empty.addView(text("Queued videos and photos appear here with quick open actions", 13, TEXT_MUTED, false));
            vSpace(empty, 16);
            Button goSave = primaryButton("Go to Save");
            goSave.setOnClickListener(v -> {
                activeTab = TAB_SAVE;
                renderActiveTab();
            });
            empty.addView(goSave, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
            pageContainer.addView(empty);
            return;
        }

        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.US);
        LinearLayout listCard = column();
        listCard.setBackground(box(BG_CARD, 16, LINE));
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);

        for (int i = 0; i < filtered.size(); i++) {
            final DownloadStore.Record rec = filtered.get(i);
            ProgressState mem = activeProgress.get(rec.id);
            String stateLabel;
            if (mem != null) {
                stateLabel = mem.failed ? "Failed" : (mem.done ? "Saved" : (mem.total > 0 ? "Downloading " + mem.percent + "%" : "Downloading"));
            } else if (rec.downloadId >= 0) {
                stateLabel = queryDownloadState(dm, rec.downloadId);
            } else if ("failed".equals(rec.state)) {
                stateLabel = "Failed";
            } else if ("downloading".equals(rec.state)) {
                stateLabel = "Downloading";
            } else {
                stateLabel = "Saved";
            }
            int dotColor = "Saved".equals(stateLabel) ? GREEN : ("Failed".equals(stateLabel) ? RED : AMBER);

            LinearLayout item = column();
            item.setPadding(dp(16), dp(14), dp(16), dp(14));

            LinearLayout top = row();
            View dot = new View(this);
            dot.setBackground(box(dotColor, 4, 0));
            top.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            hSpace(top, 8);
            top.addView(text(rec.title, 14, TEXT_PRIMARY, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(text(stateLabel, 12, dotColor == GREEN ? TEXT_SECONDARY : dotColor, false));
            item.addView(top);

            vSpace(item, 4);
            String when = rec.timestamp > 0 ? fmt.format(new Date(rec.timestamp)) : "";
            TextView fn = text(rec.filename + (when.isEmpty() ? "" : " · " + when), 12, TEXT_MUTED, false);
            fn.setSingleLine(true);
            fn.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            item.addView(fn);

            vSpace(item, 10);
            LinearLayout btns = row();

            Button openBtn = secondaryButton("Open");
            openBtn.setOnClickListener(v -> openDownload(dm, rec));
            btns.addView(openBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

            hSpace(btns, 8);
            Button refetchBtn = ghostButton("Re-fetch", TEXT_SECONDARY);
            refetchBtn.setOnClickListener(v -> {
                currentInputText = rec.sourceUrl;
                activeTab = TAB_SAVE;
                renderActiveTab();
                resolveCurrentLink();
            });
            btns.addView(refetchBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));

            hSpace(btns, 8);
            ImageButton removeBtn = new ImageButton(this);
            removeBtn.setBackground(box(0x00000000, 8, LINE));
            removeBtn.setImageDrawable(icon("ic_trash", TEXT_MUTED, 16));
            removeBtn.setContentDescription("Remove");
            removeBtn.setOnClickListener(v -> {
                DownloadStore.remove(this, rec.id);
                renderActiveTab();
            });
            btns.addView(removeBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

            item.addView(btns);
            listCard.addView(item);

            if (i < filtered.size() - 1) {
                listCard.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
            }
        }
        pageContainer.addView(listCard);
        addCopyrightFooter(pageContainer);
    }

    private String savedFilterLabel(String filter) {
        switch (filter) {
            case "video": return "Videos";
            case "photo": return "Photos";
            case "profile": return "Profiles";
            default: return "All";
        }
    }

    private String queryDownloadState(DownloadManager dm, long downloadId) {
        if (dm == null || downloadId < 0) return "Queued";
        Cursor c = null;
        try {
            DownloadManager.Query q = new DownloadManager.Query().setFilterById(downloadId);
            c = dm.query(q);
            if (c != null && c.moveToFirst()) {
                int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                if (status == DownloadManager.STATUS_SUCCESSFUL) return "Saved";
                if (status == DownloadManager.STATUS_FAILED) return "Failed";
                if (status == DownloadManager.STATUS_RUNNING) return "Downloading";
                return "Pending";
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return "Saved";
    }

    private void openUri(Uri uri, boolean isVideo) {
        try {
            if (uri == null || "file".equals(uri.getScheme())) {
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
                return;
            }
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, isVideo ? "video/mp4" : "image/jpeg");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(view);
        } catch (Exception e) {
            try {
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
            } catch (Exception ignored) {
            }
        }
    }

    private void openDownload(DownloadManager dm, DownloadStore.Record rec) {
        try {
            if (rec.uriString != null && !rec.uriString.isEmpty()) {
                openUri(Uri.parse(rec.uriString), rec.video);
                return;
            }
            Uri uri = (dm != null && rec.downloadId >= 0) ? dm.getUriForDownloadedFile(rec.downloadId) : null;
            openUri(uri, rec.video);
        } catch (Exception e) {
            openUri(null, rec.video);
        }
    }

    private void confirmClearHistory() {
        new AlertDialog.Builder(this)
            .setTitle("Clear saved history")
            .setMessage("Removes items from this list only. Files stay in your Downloads folder.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear", (d, w) -> {
                DownloadStore.clear(this);
                renderActiveTab();
            })
            .show();
    }

    // -------------------------------------------------------------------------
    // ABOUT TAB
    // -------------------------------------------------------------------------
    private void renderAboutTab() {
        pageContainer.addView(text("How to share from Instagram", 18, TEXT_PRIMARY, true));
        vSpace(pageContainer, 12);

        LinearLayout steps = column();
        steps.setBackground(box(BG_CARD, 16, LINE));
        addStepRow(steps, "1", "Open a public reel, post or profile in Instagram", true);
        addStepRow(steps, "2", "Tap Share, then select instantz", true);
        addStepRow(steps, "3", "Wait for metadata, then tap Download video or photo", false);
        pageContainer.addView(steps);

        vSpace(pageContainer, 24);
        pageContainer.addView(text("Supported link formats", 16, TEXT_PRIMARY, true));
        vSpace(pageContainer, 12);

        LinearLayout formats = column();
        formats.setBackground(box(BG_CARD, 16, LINE));
        addFormatRow(formats, MediaResolver.KIND_REEL, "Reel", "instagram.com/reel/<code>/", true);
        addFormatRow(formats, MediaResolver.KIND_POST, "Post & Carousel", "instagram.com/p/<code>/", true);
        addFormatRow(formats, MediaResolver.KIND_PROFILE, "Profile", "instagram.com/<user>/", false);
        pageContainer.addView(formats);

        vSpace(pageContainer, 24);
        pageContainer.addView(text("Limitations", 16, TEXT_PRIMARY, true));
        vSpace(pageContainer, 12);

        LinearLayout limits = column();
        limits.setBackground(box(BG_CARD, 16, LINE));
        limits.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView body = text(
            "instantz reads only publicly exposed metadata and embed pages at maximum available resolution. Private accounts and active stories require sign-in on Instagram and are not bypassed. Files download exactly as served: existing watermarks are not stripped and separate audio tracks are not merged.",
            13, TEXT_SECONDARY, false
        );
        body.setLineSpacing(dp(4), 1f);
        limits.addView(body);
        pageContainer.addView(limits);

        vSpace(pageContainer, 20);
        pageContainer.addView(text("instantz 2.5 · Local · Ad-free", 12, TEXT_MUTED, false));
        addCopyrightFooter(pageContainer);
    }

    private void addStepRow(LinearLayout parent, String num, String label, boolean withDivider) {
        LinearLayout r = row();
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView badge = text(num, 12, TEXT_PRIMARY, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(box(BG_RAISED, 6, LINE));
        r.addView(badge, new LinearLayout.LayoutParams(dp(24), dp(24)));
        hSpace(r, 12);
        r.addView(text(label, 14, TEXT_SECONDARY, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
        if (withDivider) {
            parent.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
        }
    }

    private void addFormatRow(LinearLayout parent, String kind, String title, String pattern, boolean withDivider) {
        LinearLayout r = row();
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setClickable(true);
        r.setOnClickListener(v -> selectCategory(kind, true));
        LinearLayout col = column();
        col.addView(text(title, 14, TEXT_PRIMARY, true));
        vSpace(col, 2);
        TextView pat = text(pattern, 12, TEXT_MUTED, false);
        pat.setTypeface(Typeface.MONOSPACE);
        col.addView(pat);
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(text("Try", 12, TEXT_SECONDARY, true));
        parent.addView(r);
        if (withDivider) {
            parent.addView(divider(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.75f))));
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && urlInput != null && urlInput.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
        }
    }

    private void showKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", activeTab);
        out.putString("cat", activeCategory);
        out.putString("url", currentInputText);
        out.putString("filter", activeSavedFilter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (activeTab == TAB_SAVE && queueContainer != null) {
            renderOverviewAndQueue();
        }
    }

    @Override
    protected void onPause() {
        stopQueuePolling();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopQueuePolling();
        generation++;
        worker.shutdownNow();
        super.onDestroy();
    }
}
