package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Drawn person (آدمک) whose pose matches the current activity kind
 *  (v0.1.76, owner's request «ایکن آدمک متناسب هم بذار»): standing
 *  when nothing is known, upright stride walking, leaning with
 *  swinging arms fast-walking, deep lean and split legs running.
 *  Vector lines only — no emoji, no bitmap, tinted by the theme. */
public class PersonIconView extends View {
    int kind = Movement.UNKNOWN;
    int color = 0xFF0D7A86;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public PersonIconView(Context c) { super(c); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int s = (int) (44 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(s, s);
    }

    // pose joints {headX,headY, hipX,hipY, hand1, hand2, knee1,foot1,
    // knee2,foot2} in a 100x100 box, facing left (RTL forward)
    private float[][] joints() {
        switch (Movement.personPose(kind)) {
            case Movement.RUN:
                return new float[][]{{34, 16}, {52, 48}, {30, 44}, {66, 38},
                        {34, 68}, {16, 88}, {72, 62}, {88, 82}};
            case Movement.FAST_WALK:
                return new float[][]{{40, 14}, {52, 48}, {34, 46}, {64, 42},
                        {38, 70}, {26, 92}, {66, 68}, {78, 90}};
            case Movement.WALK:
                return new float[][]{{46, 13}, {52, 47}, {38, 48}, {62, 46},
                        {42, 70}, {34, 92}, {62, 69}, {70, 92}};
            default: // standing, honest when activity is unknown
                return new float[][]{{50, 13}, {50, 47}, {38, 58}, {62, 58},
                        {46, 70}, {44, 92}, {54, 70}, {56, 92}};
        }
    }

    @Override protected void onDraw(Canvas cv) {
        float s = Math.min(getWidth(), getHeight()) / 100f;
        float[][] j = joints();
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        cv.drawCircle(j[0][0] * s, j[0][1] * s, 9 * s, p); // head
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7 * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float neckX = j[0][0] + (j[1][0] - j[0][0]) * 0.28f;
        float neckY = j[0][1] + (j[1][1] - j[0][1]) * 0.28f;
        cv.drawLine(neckX * s, neckY * s, j[1][0] * s, j[1][1] * s, p); // torso
        cv.drawLine(neckX * s, neckY * s, j[2][0] * s, j[2][1] * s, p); // arm 1
        cv.drawLine(neckX * s, neckY * s, j[3][0] * s, j[3][1] * s, p); // arm 2
        cv.drawLine(j[1][0] * s, j[1][1] * s, j[4][0] * s, j[4][1] * s, p);
        cv.drawLine(j[4][0] * s, j[4][1] * s, j[5][0] * s, j[5][1] * s, p);
        cv.drawLine(j[1][0] * s, j[1][1] * s, j[6][0] * s, j[6][1] * s, p);
        cv.drawLine(j[6][0] * s, j[6][1] * s, j[7][0] * s, j[7][1] * s, p);
    }
}
