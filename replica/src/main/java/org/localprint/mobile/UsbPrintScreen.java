package org.localprint.mobile;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

final class UsbPrintScreen {
    private static final int CANVAS = 0xffedf1f7, WHITE = 0xffffffff, PANEL = 0xfff5f7fb;
    private static final int INK = 0xff172334, MUTED = 0xff526178, ACCENT = 0xff3154c8;
    private static final int TINT = 0xffe8eeff, LINE = 0xffdbe3ef;
    private final Activity activity;
    final boolean wide;
    final LinearLayout header, printer, picker, document, previewActions, diagnostics, resultCard;
    final TextView connection, model, status, pickHint, result, fileName, fileSummary, last;
    final ImageView preview;
    final FrameLayout paper;
    final ProgressBar progress;

    UsbPrintScreen(Activity activity) {
        this.activity = activity;
        wide = activity.getResources().getConfiguration().screenWidthDp >= 600;
        LinearLayout root = column();
        root.setBackgroundColor(CANVAS);
        int width = Math.min(dp(1160), activity.getResources().getDisplayMetrics().widthPixels);
        FrameLayout appBar = new FrameLayout(activity);
        appBar.setBackgroundColor(WHITE);
        appBar.setElevation(dp(1));
        root.addView(appBar);
        header = row();
        int margin = dp(wide ? 24 : 16);
        header.setPadding(margin, dp(11), margin, dp(11));
        appBar.addView(header, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER));
        addBrand();

        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout center = new FrameLayout(activity);
        scroll.addView(center);
        LinearLayout content = wide ? row() : column();
        content.setGravity(Gravity.TOP);
        center.addView(content, new FrameLayout.LayoutParams(width, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        content.setPadding(margin, dp(16), margin, dp(16));
        LinearLayout rail = wide ? column() : content;
        if (wide) content.addView(rail, new LinearLayout.LayoutParams(dp(Math.min(296,
                Math.max(212, activity.getResources().getConfiguration().screenWidthDp / 3))), -2));
        printer = card(rail);
        LinearLayout deviceHeader = row();
        printer.addView(deviceHeader);
        TextView deviceTitle = text(deviceHeader, "打印机", 15, INK, true);
        deviceTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        connection = text(deviceHeader, "", 12, MUTED, true);
        connection.setPadding(dp(10), dp(5), dp(10), dp(5));
        model = text(printer, "", 21, INK, true);
        gap(model, 9);
        status = text(printer, "", 14, MUTED, false);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        printer.addView(progress, new LinearLayout.LayoutParams(-1, dp(6)));
        resultCard = card(rail);
        text(resultCard, "上次操作", 13, ACCENT, true);
        result = text(resultCard, "", 14, INK, false);
        diagnostics = card(rail);
        last = text(diagnostics, "", 14, MUTED, false);
        last.setTextIsSelectable(true);

        LinearLayout workspace = wide ? column() : content;
        if (wide) {
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1);
            right.setMarginStart(dp(16));
            content.addView(workspace, right);
        }
        picker = card(workspace);
        text(picker, "打印文档", 19, INK, true);
        pickHint = addEmptyDocument();

        document = card(workspace);
        gap(document, 0);
        text(document, "打印预览", 19, INK, true);
        fileName = text(document, "", 16, INK, true);
        gap(fileName, 6);
        fileSummary = text(document, "", 14, MUTED, false);
        paper = new FrameLayout(activity);
        paper.setPadding(dp(14), dp(14), dp(14), dp(14));
        paper.setBackground(panel(CANVAS));
        paper.setClipToPadding(false);
        paper.setClipChildren(false);
        int displayHeight = activity.getResources().getConfiguration().screenHeightDp;
        int height = wide
                ? Math.min(540, Math.max(144, displayHeight - 326))
                : Math.min(392, Math.max(170, displayHeight - 312));
        LinearLayout.LayoutParams paperBox = new LinearLayout.LayoutParams(-1, dp(height));
        paperBox.topMargin = dp(12);
        document.addView(paper, paperBox);
        preview = new ImageView(activity);
        preview.setContentDescription("PDF 首页预览");
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setMaxHeight(dp(height - 28));
        preview.setBackgroundColor(WHITE);
        preview.setElevation(dp(3));
        paper.addView(preview, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        previewActions = row();
        if (wide && displayHeight >= 500) document.addView(previewActions);
        else {
            previewActions.setPadding(margin, dp(10), margin, dp(10));
            previewActions.setBackgroundColor(WHITE);
            previewActions.setElevation(dp(2));
            root.addView(previewActions);
        }
        activity.setContentView(root);
    }

    private void addBrand() {
        ImageView mark = new ImageView(activity);
        mark.setImageDrawable(activity.getApplicationInfo().loadIcon(activity.getPackageManager()));
        header.addView(mark, new LinearLayout.LayoutParams(dp(43), dp(43)));
        LinearLayout brand = column();
        LinearLayout.LayoutParams brandBox = new LinearLayout.LayoutParams(0, -2, 1);
        brandBox.setMarginStart(dp(11));
        header.addView(brand, brandBox);
        text(brand, activity.getApplicationInfo().loadLabel(activity.getPackageManager()), 21, INK, true);
        text(brand, activity.getApplicationInfo().loadDescription(activity.getPackageManager()), 12, MUTED, false);
    }

    private TextView addEmptyDocument() {
        LinearLayout empty = wide ? column() : row();
        empty.setGravity(wide ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        empty.setPadding(dp(13), dp(11), dp(13), dp(11));
        empty.setMinimumHeight(dp(wide ? 200 : 90));
        empty.setBackground(panel(PANEL));
        picker.addView(empty);
        gap(empty, 9);
        ImageView icon = new ImageView(activity);
        int glyph = activity.getResources().getIdentifier("ic_document_preview", "drawable", activity.getPackageName());
        icon.setImageResource(glyph);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        empty.addView(icon, new LinearLayout.LayoutParams(dp(wide ? 67 : 48), dp(wide ? 67 : 48)));
        LinearLayout labels = column();
        if (wide) labels.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams labelBox = new LinearLayout.LayoutParams(wide ? -2 : 0, -2, wide ? 0 : 1);
        if (wide) labelBox.topMargin = dp(8);
        else labelBox.setMarginStart(dp(12));
        empty.addView(labels, labelBox);
        TextView label = text(labels, "PDF 文件", 15, INK, true);
        TextView hint = text(labels, "", 13, MUTED, false);
        if (wide) {
            label.setGravity(Gravity.CENTER);
            hint.setGravity(Gravity.CENTER);
        }
        return hint;
    }

    void showConnection(String label, boolean online, boolean ready) {
        connection.setText(label);
        connection.setTextColor(ready ? 0xff1f644c : online ? ACCENT : MUTED);
        connection.setBackground(panel(ready ? 0xffe4f2e9 : online ? TINT : CANVAS));
    }

    Button button(LinearLayout parent, String label, boolean primary, Runnable action) {
        Button button = new Button(activity);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(parent == header ? 14 : 16);
        if (parent == header) {
            button.setMinWidth(dp(64));
            button.setMinimumWidth(dp(64));
        }
        if (primary) button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setTextColor(new ColorStateList(states, new int[]{MUTED, primary ? WHITE : ACCENT}));
        StateListDrawable surface = new StateListDrawable();
        surface.addState(states[0], panel(PANEL));
        surface.addState(states[1], panel(primary ? ACCENT : TINT));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x2dffffff : 0x223154c8), surface, null));
        button.setStateListAnimator(null);
        button.setOnClickListener(v -> action.run());
        if (parent == previewActions) {
            LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(0, -2, primary ? 2 : 1);
            if (previewActions.getParent() == document) box.topMargin = dp(10);
            if (!primary) box.setMarginEnd(dp(10));
            parent.addView(button, primary ? parent.getChildCount() : 0, box);
            return button;
        }
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(parent == header ? -2 : -1, -2);
        box.topMargin = parent == header ? 0 : dp(10);
        if (parent == header) box.setMarginStart(dp(8));
        if (parent == diagnostics) parent.addView(button, parent.indexOfChild(last), box);
        else parent.addView(button, box);
        return button;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(panel(WHITE));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, -2);
        box.topMargin = parent.getChildCount() == 0 ? 0 : dp(12);
        parent.addView(card, box);
        return card;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(LinearLayout parent, CharSequence label, int size, int color, boolean bold) {
        TextView text = new TextView(activity);
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setPadding(0, dp(2), 0, dp(2));
        parent.addView(text);
        return text;
    }

    private GradientDrawable panel(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(color == WHITE ? 16 : 10));
        if (color == WHITE) shape.setStroke(dp(1), LINE);
        return shape;
    }

    private void gap(View view, int top) {
        LinearLayout.LayoutParams box = (LinearLayout.LayoutParams) view.getLayoutParams();
        box.topMargin = dp(top);
        view.setLayoutParams(box);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
