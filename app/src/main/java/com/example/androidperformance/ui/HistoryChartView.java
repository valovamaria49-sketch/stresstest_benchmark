package com.example.androidperformance.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.example.androidperformance.model.TestSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Рисует график медианного времени по сохранённым сериям и выделяет текущую серию. */
public class HistoryChartView extends View {
    private List<TestSession> sessions = new ArrayList<>();
    private long currentSessionId;
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Создаёт представление графика из XML и настраивает кисти для осей, линии и точек. */
    public HistoryChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        axisPaint.setColor(Color.rgb(96, 116, 128));
        axisPaint.setTextSize(dp(11));
        axisPaint.setStrokeWidth(dp(1));
        linePaint.setColor(Color.rgb(46, 111, 121));
        linePaint.setStrokeWidth(dp(2));
        pointPaint.setColor(Color.rgb(46, 111, 121));
    }

    /** Принимает хронологический список серий и идентификатор текущей серии, обновляет описание для доступности и перерисовывает график. */
    public void setSessions(List<TestSession> sessions, long currentId) {
        this.sessions = new ArrayList<>(sessions);
        currentSessionId = currentId;
        setContentDescription(sessions.isEmpty() ? getContext().getString(com.example.androidperformance.R.string.chart_empty)
                : getContext().getString(com.example.androidperformance.R.string.chart_count, sessions.size()));
        invalidate();
    }

    /** Рисует оси, подписи и точки медианного времени. Для пустой истории показывает сообщение, текущую серию выделяет оранжевым. */
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(50);
        float top = dp(22);
        float right = getWidth() - dp(16);
        float bottom = getHeight() - dp(32);
        if (right <= left || bottom <= top) return;

        axisPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("мс", 0, dp(13), axisPaint);
        canvas.drawLine(left, top, left, bottom, axisPaint);
        canvas.drawLine(left, bottom, right, bottom, axisPaint);

        if (sessions.isEmpty()) {
            axisPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(getContext().getString(com.example.androidperformance.R.string.chart_empty),
                    (left + right) / 2, (top + bottom) / 2, axisPaint);
            return;
        }

        double maximum = 0;
        for (TestSession session : sessions) maximum = Math.max(maximum, session.medianMs);
        double upper = maximum > 0 ? maximum * 1.1 : 1.0;
        axisPaint.setTextAlign(Paint.Align.RIGHT);
        for (int tick = 0; tick <= 4; tick++) {
            double value = upper * tick / 4.0;
            float y = bottom - (bottom - top) * tick / 4f;
            canvas.drawText(String.format(Locale.getDefault(), "%.1f", value),
                    left - dp(5), y + dp(4), axisPaint);
        }

        float previousX = 0;
        float previousY = 0;
        float selectedX = 0;
        float selectedY = 0;
        boolean selected = false;
        int count = sessions.size();
        for (int i = 0; i < count; i++) {
            TestSession session = sessions.get(i);
            float x = count == 1 ? (left + right) / 2 : left + (right - left) * i / (count - 1f);
            float y = bottom - (float) (session.medianMs / upper * (bottom - top));
            if (i > 0) canvas.drawLine(previousX, previousY, x, y, linePaint);
            if (count < getWidth() / dp(6)) canvas.drawCircle(x, y, dp(2.5f), pointPaint);
            if (session.id == currentSessionId) {
                selected = true;
                selectedX = x;
                selectedY = y;
            }
            previousX = x;
            previousY = y;
        }
        if (selected) {
            pointPaint.setColor(Color.rgb(218, 112, 59));
            canvas.drawCircle(selectedX, selectedY, dp(5), pointPaint);
            pointPaint.setColor(Color.rgb(46, 111, 121));
        }
        axisPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("1", count == 1 ? (left + right) / 2 : left, bottom + dp(15), axisPaint);
        axisPaint.setTextAlign(Paint.Align.RIGHT);
        if (count > 1) canvas.drawText(String.valueOf(count), right, bottom + dp(15), axisPaint);
        axisPaint.setTextAlign(Paint.Align.CENTER);
        if (count > 1) canvas.drawText("Серия", (left + right) / 2, bottom + dp(15), axisPaint);
    }

    /** Переводит размер из независимых от плотности единиц dp в пиксели экрана. */
    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
