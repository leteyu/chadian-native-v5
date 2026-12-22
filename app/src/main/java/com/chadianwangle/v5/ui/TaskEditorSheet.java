package com.chadianwangle.v5.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.chadianwangle.v5.R;
import com.chadianwangle.v5.core.DateUtils;
import com.chadianwangle.v5.core.SpringEngine;
import com.chadianwangle.v5.core.TaskLogic;
import com.chadianwangle.v5.core.ThemeTokens;
import com.chadianwangle.v5.model.AppModels;
import com.chadianwangle.v5.model.AppModels.MeshSkin;
import com.chadianwangle.v5.model.AppModels.TaskItem;

import java.util.Calendar;

/**
 * Pure Native Quick-Add Action Sheet & Full Task Create/Edit Sheet.
 * - Quick-Add: 4 iridescent orb templates (Homework / Exam / Chapter / Sync or Connect Chaoxing)
 * - Editor: Title, Course, Semester, Type chips, Due Date presets + native DatePicker & TimePicker,
 *   Progress quick stops (0..100%) + SeekBar, Notes, Save & 2-step Delete.
 */
public final class TaskEditorSheet {

    public interface QuickAddCallbacks {
        void onPickTemplate(String presetType);
        void onSyncOrConnect();
    }

    public interface EditorCallbacks {
        void onSave(TaskItem item);
        void onDelete(String taskId);
    }

    private TaskEditorSheet() {}

    public static void openQuickAdd(
            Context ctx, BottomSheetHost host, boolean cxConnected,
            ThemeTokens.Palette p, QuickAddCallbacks cb) {
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        Object[][] items = {
            {"新建作业卡", "记录课程作业、实验报告与截止时间", R.drawable.ic_edit, ThemeTokens.MESH_SKINS[0], "作业"},
            {"新建考试卡", "记录期中/期末考试，支持一键入日历", R.drawable.ic_calendar, ThemeTokens.MESH_SKINS[4], "考试"},
            {"新建章节卡", "跟踪网课章节视频与任务点进度", R.drawable.ic_notebook, ThemeTokens.MESH_SKINS[2], "章节学习"},
            {cxConnected ? "立即同步学习通" : "连接学习通账号",
                    cxConnected ? "直连官方接口刷新最新作业、考试与通知" : "支持官方网页 / 扫码 / 密码 / 短信 4 种登录",
                    R.drawable.ic_sync, ThemeTokens.MESH_SKINS[5], "__sync__"}
        };

        for (int i = 0; i < items.length; i++) {
            final String title = (String) items[i][0];
            final String desc = (String) items[i][1];
            final int iconRes = (Integer) items[i][2];
            final MeshSkin skin = (MeshSkin) items[i][3];
            final String action = (String) items[i][4];

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 13), UiKit.dp(ctx, 14), UiKit.dp(ctx, 13));
            row.setBackground(UiKit.roundRect(p.tonal, UiKit.dpf(ctx, 20f),
                    Math.max(1, UiKit.dp(ctx, 0.6f)), p.border));

            FrameLayout orb = new FrameLayout(ctx);
            orb.setBackground(UiKit.gradCircle(skin.gradStart, skin.gradEnd,
                    Math.max(1, UiKit.dp(ctx, 0.8f)), 0x80FFFFFF));
            ImageView ic = UiKit.iconView(ctx, iconRes, 20, skin.inkPrimary);
            orb.addView(ic, new FrameLayout.LayoutParams(UiKit.dp(ctx, 20), UiKit.dp(ctx, 20), Gravity.CENTER));
            row.addView(orb, new LinearLayout.LayoutParams(UiKit.dp(ctx, 44), UiKit.dp(ctx, 44)));

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(UiKit.label(ctx, title, 15f, p.textPrimary, true));
            TextView sub = UiKit.label(ctx, desc, 12f, p.textMuted, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = UiKit.dp(ctx, 2);
            col.addView(sub, slp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = UiKit.dp(ctx, 13);
            row.addView(col, clp);

            ImageView chev = UiKit.iconView(ctx, R.drawable.ic_chevron_right, 15, p.textMuted);
            row.addView(chev);

            UiKit.attachPress(row, SpringEngine.PRESS_ROW);
            row.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                host.dismiss();
                if ("__sync__".equals(action)) {
                    if (cb != null) cb.onSyncOrConnect();
                } else {
                    if (cb != null) cb.onPickTemplate(action);
                }
            });

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = UiKit.dp(ctx, 10);
            body.addView(row, rlp);
        }

        host.showSheet("添加或同步卡片", "选择快速模板创建任务卡", body, p, null);
    }

    public static void openEditor(
            Context ctx, BottomSheetHost host, TaskItem existing, String presetType,
            ThemeTokens.Palette p, EditorCallbacks cb) {
        final boolean isEdit = existing != null;
        final TaskItem draft = isEdit ? existing.copy() : new TaskItem();
        if (!isEdit) {
            draft.id = AppModels.newTaskId();
            draft.type = (presetType != null && !presetType.isEmpty()) ? presetType : "作业";
            draft.source = "manual";
            draft.createdAt = DateUtils.nowIso();
            draft.dueAt = DateUtils.buildPresetDueIso(1, 23, 59);
        }

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);

        // Title
        body.addView(sectionLabel(ctx, "任务标题 *", p));
        EditText titleEt = styledInput(ctx, "例如：数据结构实验三报告", draft.title, p, false);
        body.addView(titleEt, fieldMargin(ctx));

        // Course + Semester (2-col)
        LinearLayout csRow = new LinearLayout(ctx);
        csRow.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout cCol = new LinearLayout(ctx);
        cCol.setOrientation(LinearLayout.VERTICAL);
        cCol.addView(sectionLabel(ctx, "所属课程", p));
        EditText courseEt = styledInput(ctx, "课程名", draft.course, p, false);
        cCol.addView(courseEt, fieldMargin(ctx));
        csRow.addView(cCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.15f));

        LinearLayout sCol = new LinearLayout(ctx);
        sCol.setOrientation(LinearLayout.VERTICAL);
        sCol.addView(sectionLabel(ctx, "学期（选填）", p));
        EditText semEt = styledInput(ctx, "如 2026春", draft.semester, p, false);
        sCol.addView(semEt, fieldMargin(ctx));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f);
        sclp.leftMargin = UiKit.dp(ctx, 10);
        csRow.addView(sCol, sclp);

        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = UiKit.dp(ctx, 12);
        body.addView(csRow, csLp);

        // Type chips
        body.addView(sectionLabel(ctx, "任务类型", p), topMargin(ctx, 12));
        HorizontalScrollView typeScroll = new HorizontalScrollView(ctx);
        typeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout typeRow = new LinearLayout(ctx);
        typeRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] selType = {draft.type != null && !draft.type.isEmpty() ? draft.type : "作业"};
        final TextView[] typeChips = new TextView[AppModels.TASK_TYPES.length];

        Runnable refreshTypeChips = () -> {
            for (int i = 0; i < AppModels.TASK_TYPES.length; i++) {
                boolean active = AppModels.TASK_TYPES[i].equals(selType[0]);
                typeChips[i].setTextColor(active ? p.inkFg : p.textSecondary);
                typeChips[i].setBackground(UiKit.pill(active ? p.inkBg : p.tonal, 0, 0));
            }
        };

        for (int i = 0; i < AppModels.TASK_TYPES.length; i++) {
            final String tp = AppModels.TASK_TYPES[i];
            TextView chip = UiKit.pillButton(ctx, tp, p.tonal, p.textSecondary, 0, 32);
            chip.setTextSize(12f);
            chip.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                selType[0] = tp;
                refreshTypeChips.run();
            });
            typeChips[i] = chip;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 32));
            if (i > 0) clp.leftMargin = UiKit.dp(ctx, 6);
            typeRow.addView(chip, clp);
        }
        refreshTypeChips.run();
        typeScroll.addView(typeRow);
        body.addView(typeScroll, fieldMargin(ctx));

        // Due Date display + Native Date/Time picker + Presets
        body.addView(sectionLabel(ctx, "截止时间", p), topMargin(ctx, 12));
        final String[] dueIso = {draft.dueAt != null ? draft.dueAt : ""};
        LinearLayout dueBox = new LinearLayout(ctx);
        dueBox.setOrientation(LinearLayout.HORIZONTAL);
        dueBox.setGravity(Gravity.CENTER_VERTICAL);
        dueBox.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 11), UiKit.dp(ctx, 12), UiKit.dp(ctx, 11));
        dueBox.setBackground(UiKit.roundRect(p.input, UiKit.dpf(ctx, 14f), 0, 0));

        ImageView calIc = UiKit.iconView(ctx, R.drawable.ic_calendar, 16, p.textSecondary);
        dueBox.addView(calIc);
        TextView dueLabel = UiKit.label(ctx, "", 13.5f, p.textPrimary, true);
        LinearLayout.LayoutParams dllp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        dllp.leftMargin = UiKit.dp(ctx, 9);
        dueBox.addView(dueLabel, dllp);
        TextView pickHint = UiKit.label(ctx, "选择日期时间", 11.5f, p.accent, true);
        dueBox.addView(pickHint);

        Runnable refreshDueLabel = () -> {
            long ms = DateUtils.parseDueMs(dueIso[0]);
            dueLabel.setText(ms > 0 ? DateUtils.formatFullDateTime(ms) : "未设置截止时间");
            dueLabel.setTextColor(ms > 0 ? p.textPrimary : p.textMuted);
        };
        refreshDueLabel.run();

        UiKit.attachPress(dueBox, SpringEngine.PRESS_ROW);
        dueBox.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            long ms = DateUtils.parseDueMs(dueIso[0]);
            if (ms > 0) cal.setTimeInMillis(ms);
            else { cal.set(Calendar.HOUR_OF_DAY, 23); cal.set(Calendar.MINUTE, 59); }
            new DatePickerDialog(ctx, (dp, y, mo, d) -> {
                new TimePickerDialog(ctx, (tp, h, mi) -> {
                    Calendar picked = Calendar.getInstance();
                    picked.set(y, mo, d, h, mi, 0);
                    picked.set(Calendar.MILLISECOND, 0);
                    dueIso[0] = DateUtils.toLocalIso(picked.getTimeInMillis());
                    refreshDueLabel.run();
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show();
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });
        body.addView(dueBox, fieldMargin(ctx));

        // Quick due presets
        HorizontalScrollView presetScroll = new HorizontalScrollView(ctx);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        Object[][] duePresets = {
            {"今天 23:59", 0}, {"明天 23:59", 1}, {"3 天后", 3}, {"下周", 7}, {"清除", -1}
        };
        for (int i = 0; i < duePresets.length; i++) {
            final String lbl = (String) duePresets[i][0];
            final int addDays = (Integer) duePresets[i][1];
            TextView pb = UiKit.pillButton(ctx, lbl, p.tonal, addDays < 0 ? p.danger : p.textSecondary, 0, 30);
            pb.setTextSize(11.5f);
            pb.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                dueIso[0] = addDays < 0 ? "" : DateUtils.buildPresetDueIso(addDays, 23, 59);
                refreshDueLabel.run();
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, UiKit.dp(ctx, 30));
            if (i > 0) plp.leftMargin = UiKit.dp(ctx, 6);
            presetRow.addView(pb, plp);
        }
        presetScroll.addView(presetRow);
        body.addView(presetScroll, topMargin(ctx, 8));

        // Progress quick stops + SeekBar
        final int[] progVal = {draft.done ? 100 : draft.progress};
        LinearLayout progHead = new LinearLayout(ctx);
        progHead.setOrientation(LinearLayout.HORIZONTAL);
        progHead.setGravity(Gravity.CENTER_VERTICAL);
        progHead.addView(sectionLabel(ctx, "当前进度", p),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView progBadge = UiKit.label(ctx, progVal[0] + "%", 13f, p.textPrimary, true);
        progHead.addView(progBadge);
        body.addView(progHead, topMargin(ctx, 14));

        SeekBar seek = new SeekBar(ctx);
        seek.setMax(100);
        seek.setProgress(progVal[0]);
        LinearLayout stopRow = new LinearLayout(ctx);
        stopRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] stops = {0, 25, 50, 75, 100};
        final TextView[] stopBtns = new TextView[stops.length];

        Runnable refreshProgUi = () -> {
            progBadge.setText(progVal[0] + "%");
            for (int i = 0; i < stops.length; i++) {
                boolean active = stops[i] == progVal[0];
                stopBtns[i].setTextColor(active ? p.inkFg : p.textSecondary);
                stopBtns[i].setBackground(UiKit.pill(active ? p.inkBg : p.tonal, 0, 0));
            }
        };

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                progVal[0] = progress;
                refreshProgUi.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        body.addView(seek, fieldMargin(ctx));

        for (int i = 0; i < stops.length; i++) {
            final int st = stops[i];
            TextView b = UiKit.pillButton(ctx, st + "%", p.tonal, p.textSecondary, 0, 30);
            b.setTextSize(11.5f);
            b.setOnClickListener(v -> {
                SpringEngine.hapticTick(v);
                progVal[0] = st;
                seek.setProgress(st);
                refreshProgUi.run();
            });
            stopBtns[i] = b;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, UiKit.dp(ctx, 30), 1f);
            if (i > 0) slp.leftMargin = UiKit.dp(ctx, 6);
            stopRow.addView(b, slp);
        }
        refreshProgUi.run();
        body.addView(stopRow, topMargin(ctx, 6));

        // Note
        body.addView(sectionLabel(ctx, "备注（选填）", p), topMargin(ctx, 12));
        EditText noteEt = styledInput(ctx, "补充提交要求、考场地点或复习重点…", draft.note, p, true);
        body.addView(noteEt, fieldMargin(ctx));

        // Save + 2-Step Delete buttons
        TextView saveBtn = UiKit.pillButton(ctx, isEdit ? "保存修改" : "创建任务卡片", p.inkBg, p.inkFg, 0, 46);
        saveBtn.setOnClickListener(v -> {
            String title = titleEt.getText().toString().trim();
            if (title.isEmpty()) {
                titleEt.setError("请输入任务标题");
                titleEt.requestFocus();
                return;
            }
            SpringEngine.hapticConfirm(v);
            draft.title = title;
            draft.course = courseEt.getText().toString().trim();
            draft.semester = semEt.getText().toString().trim();
            draft.type = selType[0];
            if (!"chaoxing".equals(draft.source)) {
                draft.sourceKind = TaskLogic.taskKindKey(draft);
            }
            draft.dueAt = dueIso[0];
            draft.progress = progVal[0];
            draft.done = progVal[0] >= 100;
            draft.note = noteEt.getText().toString().trim();
            if ("chaoxing".equals(draft.source)) draft.manualOverride = true;
            draft.updatedAt = DateUtils.nowIso();
            host.dismiss();
            if (cb != null) cb.onSave(draft);
        });
        body.addView(saveBtn, topMargin(ctx, 16));

        if (isEdit) {
            final boolean[] armed = {false};
            TextView delBtn = UiKit.pillButton(ctx, "删除该任务卡片", p.dangerSoft, p.danger, 0, 42);
            delBtn.setOnClickListener(v -> {
                if (!armed[0]) {
                    armed[0] = true;
                    SpringEngine.hapticTick(v);
                    delBtn.setText("再次轻点确认删除");
                    delBtn.setBackground(UiKit.pill(p.danger, 0, 0));
                    delBtn.setTextColor(0xFFFFFFFF);
                } else {
                    SpringEngine.hapticConfirm(v);
                    host.dismiss();
                    if (cb != null) cb.onDelete(draft.id);
                }
            });
            body.addView(delBtn, topMargin(ctx, 8));
        }

        host.showSheet(isEdit ? "编辑任务卡片" : "新建任务卡片",
                isEdit ? ("来源：" + ("chaoxing".equals(draft.source) ? "学习通同步" : "本机创建")) : "卡片将自动加入卡堆与提醒列表",
                body, p, null);
    }

    private static TextView sectionLabel(Context ctx, String text, ThemeTokens.Palette p) {
        return UiKit.label(ctx, text, 12f, p.textSecondary, true);
    }

    private static EditText styledInput(Context ctx, String hint, String value, ThemeTokens.Palette p, boolean multiline) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setText(value != null ? value : "");
        et.setTextSize(14f);
        et.setTextColor(p.textPrimary);
        et.setHintTextColor(p.textMuted);
        et.setBackground(UiKit.roundRect(p.input, UiKit.dpf(ctx, 14f), 0, 0));
        et.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 11), UiKit.dp(ctx, 14), UiKit.dp(ctx, 11));
        if (multiline) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            et.setMinLines(3);
            et.setGravity(Gravity.TOP | Gravity.START);
        } else {
            et.setSingleLine(true);
        }
        return et;
    }

    private static LinearLayout.LayoutParams fieldMargin(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, 6);
        return lp;
    }

    private static LinearLayout.LayoutParams topMargin(Context ctx, int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, dp);
        return lp;
    }
}
