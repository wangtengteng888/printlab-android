package org.localprint.mobile;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/** Single-layer, two-line JBIG with typical prediction and 128-row stripes. */
final class JbigBilevel {
    private static final int STRIPE_HEIGHT = 128;
    // T.82 Fig. 12: upper 011001, left 0101.
    private static final int TYPICAL_CONTEXT = 0x195;

    private final int columns, rows, stripeHeight;
    private final boolean typicalPrediction;
    private final byte[] above;
    private final JbigArithmeticEncoder arithmetic;
    private int rowIndex;
    private boolean previousNonTypical = true;

    JbigBilevel(OutputStream payload, int columns, int rows) {
        this(payload, columns, rows, STRIPE_HEIGHT, true);
    }

    JbigBilevel(OutputStream payload, int columns, int rows, int stripeHeight, boolean typicalPrediction) {
        this.columns = columns;
        this.rows = rows;
        this.stripeHeight = stripeHeight;
        this.typicalPrediction = typicalPrediction;
        this.above = new byte[(columns + 7) / 8];
        this.arithmetic = new JbigArithmeticEncoder(payload);
    }

    static void header(DataOutputStream out, int columns, int rows) throws IOException {
        header(out, columns, rows, 16);
    }

    static void header(DataOutputStream out, int columns, int rows, int maxAdaptiveX) throws IOException {
        header(out, columns, rows, STRIPE_HEIGHT, (maxAdaptiveX << 24) | 0x035c);
    }

    static void header(DataOutputStream out, int columns, int rows, int stripeHeight, int options) throws IOException {
        out.writeInt(0x00000100); // Lowest and highest layer 0, one plane.
        out.writeInt(columns);
        out.writeInt(rows);
        out.writeInt(stripeHeight);
        out.writeInt(options); // AT bounds, order and prediction options.
    }

    void writeRow(byte[] row) throws IOException {
        if (row.length != above.length || rowIndex >= rows) throw new IOException("JBIG 栅格尺寸不符");
        boolean nonTypical = !typicalPrediction || !Arrays.equals(row, above);
        if (typicalPrediction) arithmetic.encode(TYPICAL_CONTEXT, nonTypical == previousNonTypical ? 1 : 0);
        if (nonTypical) {
            int upper = (bit(above, 0) << 2) | (bit(above, 1) << 1) | bit(above, 2);
            int left = 0;
            for (int x = 0; x < columns; x++) {
                int value = bit(row, x);
                arithmetic.encode((upper << 4) | left, value);
                upper = ((upper << 1) | bit(above, x + 3)) & 63;
                left = ((left << 1) | value) & 15;
            }
            System.arraycopy(row, 0, above, 0, row.length);
        }
        previousNonTypical = nonTypical;
        if (++rowIndex == rows || rowIndex % stripeHeight == 0) arithmetic.finishStripe();
    }

    private int bit(byte[] data, int x) {
        return x >= columns ? 0 : (data[x >>> 3] >>> (7 - (x & 7))) & 1;
    }
}
