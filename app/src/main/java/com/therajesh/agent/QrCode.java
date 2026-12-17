package com.therajesh.agent;
// Minimal QR Code encoder (v2.28): byte mode, error-correction level M,
// versions 1-10. Written in-house because the app has no ZXing (the only
// bundled jars are TensorFlow Lite; the Node bundle's qrcode module is not
// reachable from Java). Used for the Customer Receive QR (a short LAN URL).
// Pure Java, no Android imports, so it is unit-testable on the JVM.
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

public class QrCode {
  // EC level M block table, versions 1..10:
  // {ecCodewordsPerBlock, group1Blocks, group1DataCw, group2Blocks, group2DataCw}
  private static final int[][] BLOCKS_M = {
    {10, 1, 16, 0, 0}, {16, 1, 28, 0, 0}, {26, 1, 44, 0, 0},
    {18, 2, 32, 0, 0}, {24, 2, 43, 0, 0}, {16, 4, 27, 0, 0},
    {18, 4, 31, 0, 0}, {22, 2, 38, 2, 39}, {22, 3, 36, 2, 37},
    {26, 4, 43, 1, 44}};
  private static final int[][] ALIGN = {
    {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
    {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};
  private static final int[] REMAINDER_BITS = {0, 7, 7, 7, 7, 7, 0, 0, 0, 0};

  /** Encode text as a QR module matrix (true = black), no quiet zone. */
  public static boolean[][] encode(String text) {
    byte[] data;
    try { data = text.getBytes("UTF-8"); }
    catch (UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    int version = -1;
    for (int v = 1; v <= 10; v++) {
      int capBits = dataCapacityCw(v) * 8;
      int need = 4 + (v <= 9 ? 8 : 16) + data.length * 8;
      if (need <= capBits) { version = v; break; }
    }
    if (version < 0) throw new IllegalArgumentException("Text too long for QR v10-M");
    int[] codewords = makeCodewords(data, version);
    boolean[][] best = null; int bestPenalty = Integer.MAX_VALUE;
    for (int mask = 0; mask < 8; mask++) {
      boolean[][] m = drawMatrix(codewords, version, mask);
      int p = penalty(m);
      if (p < bestPenalty) { bestPenalty = p; best = m; }
    }
    return best;
  }

  static int dataCapacityCw(int version) {
    int[] b = BLOCKS_M[version - 1];
    return b[1] * b[2] + b[3] * b[4];
  }

  // ---- data bitstream -> interleaved data + EC codewords ----
  static int[] makeCodewords(byte[] data, int version) {
    int capCw = dataCapacityCw(version);
    List<Boolean> bits = new ArrayList<>();
    appendBits(bits, 0x4, 4);                       // byte mode
    appendBits(bits, data.length, version <= 9 ? 8 : 16);
    for (byte b : data) appendBits(bits, b & 0xFF, 8);
    int capBits = capCw * 8;
    appendBits(bits, 0, Math.min(4, capBits - bits.size()));   // terminator
    appendBits(bits, 0, (8 - bits.size() % 8) % 8);            // byte align
    for (int pad = 0xEC; bits.size() < capBits; pad ^= 0xEC ^ 0x11)
      appendBits(bits, pad, 8);
    int[] dataCw = new int[capCw];
    for (int i = 0; i < capCw; i++) {
      int v = 0;
      for (int j = 0; j < 8; j++) v = (v << 1) | (bits.get(i * 8 + j) ? 1 : 0);
      dataCw[i] = v;
    }
    // Split into blocks, compute EC per block, interleave.
    int[] b = BLOCKS_M[version - 1];
    int ecLen = b[0], nBlocks = b[1] + b[3];
    int[][] blocks = new int[nBlocks][];
    int[][] ecs = new int[nBlocks][];
    int pos = 0, maxData = 0;
    for (int i = 0; i < nBlocks; i++) {
      int len = i < b[1] ? b[2] : b[4];
      blocks[i] = new int[len];
      System.arraycopy(dataCw, pos, blocks[i], 0, len);
      pos += len; maxData = Math.max(maxData, len);
      ecs[i] = reedSolomon(blocks[i], ecLen);
    }
    List<Integer> out = new ArrayList<>();
    for (int i = 0; i < maxData; i++)
      for (int[] blk : blocks) if (i < blk.length) out.add(blk[i]);
    for (int i = 0; i < ecLen; i++)
      for (int[] ec : ecs) out.add(ec[i]);
    int[] r = new int[out.size()];
    for (int i = 0; i < r.length; i++) r[i] = out.get(i);
    return r;
  }
  static void appendBits(List<Boolean> bits, int value, int len) {
    for (int i = len - 1; i >= 0; i--) bits.add(((value >>> i) & 1) != 0);
  }

  // ---- Reed-Solomon over GF(256), primitive polynomial 0x11D ----
  private static final int[] EXP = new int[512];
  private static final int[] LOG = new int[256];
  static {
    int x = 1;
    for (int i = 0; i < 255; i++) { EXP[i] = x; LOG[x] = i; x <<= 1; if (x >= 256) x ^= 0x11D; }
    for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
  }
  static int gfMul(int a, int b) {
    return (a == 0 || b == 0) ? 0 : EXP[LOG[a] + LOG[b]];
  }
  static int[] reedSolomon(int[] data, int ecLen) {
    int[] gen = {1};                                // generator polynomial
    for (int i = 0; i < ecLen; i++) {
      int[] next = new int[gen.length + 1];
      for (int j = 0; j < gen.length; j++) {
        next[j] ^= gfMul(gen[j], EXP[i]);           // * alpha^i
        next[j + 1] ^= gen[j];                      // * x
      }
      gen = next;
    }
    // gen is in ascending powers; divide data*x^ecLen by it (descending).
    int[] rem = new int[ecLen];
    for (int d : data) {
      int factor = d ^ rem[0];
      System.arraycopy(rem, 1, rem, 0, ecLen - 1);
      rem[ecLen - 1] = 0;
      for (int i = 0; i < ecLen; i++)
        rem[i] ^= gfMul(gen[ecLen - 1 - i], factor);
    }
    return rem;
  }

  // ---- matrix drawing ----
  static boolean[][] drawMatrix(int[] codewords, int version, int mask) {
    int size = version * 4 + 17;
    boolean[][] m = new boolean[size][size];
    boolean[][] fn = new boolean[size][size];       // function modules
    // Timing patterns
    for (int i = 0; i < size; i++) {
      setFn(m, fn, 6, i, i % 2 == 0);
      setFn(m, fn, i, 6, i % 2 == 0);
    }
    // Finder patterns + separators
    drawFinder(m, fn, 3, 3);
    drawFinder(m, fn, size - 4, 3);
    drawFinder(m, fn, 3, size - 4);
    // Alignment patterns
    int[] align = ALIGN[version - 1];
    for (int cy : align) for (int cx : align) {
      if ((cx == 6 && cy == 6) || (cx == 6 && cy == size - 7)
          || (cx == size - 7 && cy == 6)) continue;   // overlap with finders
      for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++)
        setFn(m, fn, cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
    }
    // Reserve format information areas (filled after masking) + dark module
    reserveFormat(m, fn);
    // Version information (versions >= 7)
    if (version >= 7) {
      int bits = versionInfoBits(version);
      for (int i = 0; i < 18; i++) {
        boolean bit = ((bits >>> i) & 1) != 0;
        setFn(m, fn, size - 11 + i % 3, i / 3, bit);
        setFn(m, fn, i / 3, size - 11 + i % 3, bit);
      }
    }
    // Data placement: zigzag from bottom-right, skipping column 6
    List<Boolean> bits = new ArrayList<>();
    for (int cw : codewords) appendBits(bits, cw, 8);
    appendBits(bits, 0, REMAINDER_BITS[version - 1]);
    int idx = 0;
    for (int right = size - 1; right >= 1; right -= 2) {
      if (right == 6) right = 5;
      for (int vert = 0; vert < size; vert++) {
        for (int j = 0; j < 2; j++) {
          int x = right - j;
          boolean upward = ((right + 1) & 2) == 0;
          int y = upward ? size - 1 - vert : vert;
          if (!fn[y][x] && idx < bits.size()) {
            boolean bit = bits.get(idx++);
            if (maskBit(mask, x, y)) bit = !bit;
            m[y][x] = bit;
          }
        }
      }
    }
    drawFormat(m, fn, mask);
    return m;
  }
  static void setFn(boolean[][] m, boolean[][] fn, int x, int y, boolean v) {
    if (x < 0 || y < 0 || x >= m.length || y >= m.length) return;
    m[y][x] = v; fn[y][x] = true;
  }
  static void drawFinder(boolean[][] m, boolean[][] fn, int cx, int cy) {
    for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
      int dist = Math.max(Math.abs(dx), Math.abs(dy));
      setFn(m, fn, cx + dx, cy + dy, dist != 2 && dist != 4);
    }
  }
  static void reserveFormat(boolean[][] m, boolean[][] fn) {
    int size = m.length;
    for (int i = 0; i < 9; i++) {
      if (!fn[8][i]) setFn(m, fn, i, 8, false);
      if (!fn[i][8]) setFn(m, fn, 8, i, false);
    }
    for (int i = 0; i < 8; i++) {
      setFn(m, fn, size - 1 - i, 8, false);
      setFn(m, fn, 8, size - 1 - i, false);
    }
    setFn(m, fn, 8, size - 8, true);                // dark module
  }
  static void drawFormat(boolean[][] m, boolean[][] fn, int mask) {
    int size = m.length;
    int data = (0b00 << 3) | mask;                  // EC level M = 00
    int rem = data;
    for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
    int bits = ((data << 10) | rem) ^ 0x5412;
    // First copy: around the top-left finder
    for (int i = 0; i <= 5; i++) setFn(m, fn, 8, i, getBit(bits, i));
    setFn(m, fn, 8, 7, getBit(bits, 6));
    setFn(m, fn, 8, 8, getBit(bits, 7));
    setFn(m, fn, 7, 8, getBit(bits, 8));
    for (int i = 9; i < 15; i++) setFn(m, fn, 14 - i, 8, getBit(bits, i));
    // Second copy: split along the other two finders
    for (int i = 0; i < 8; i++) setFn(m, fn, size - 1 - i, 8, getBit(bits, i));
    for (int i = 8; i < 15; i++) setFn(m, fn, 8, size - 15 + i, getBit(bits, i));
    setFn(m, fn, 8, size - 8, true);                // dark module
  }
  static boolean getBit(int v, int i) { return ((v >>> i) & 1) != 0; }
  static int versionInfoBits(int version) {
    int rem = version;
    for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
    return (version << 12) | rem;
  }
  static boolean maskBit(int mask, int x, int y) {
    switch (mask) {
      case 0: return (x + y) % 2 == 0;
      case 1: return y % 2 == 0;
      case 2: return x % 3 == 0;
      case 3: return (x + y) % 3 == 0;
      case 4: return (x / 3 + y / 2) % 2 == 0;
      case 5: return (x * y) % 2 + (x * y) % 3 == 0;
      case 6: return ((x * y) % 2 + (x * y) % 3) % 2 == 0;
      case 7: return ((x + y) % 2 + (x * y) % 3) % 2 == 0;
      default: throw new IllegalArgumentException("mask");
    }
  }

  // ---- mask penalty evaluation (ISO 18004 rules) ----
  static int penalty(boolean[][] m) {
    int size = m.length, score = 0;
    // Rule 1: runs of >=5 same-colour modules in rows/columns
    for (int y = 0; y < size; y++) {
      score += runPenalty(m[y]);
      boolean[] col = new boolean[size];
      for (int x = 0; x < size; x++) col[x] = m[x][y];
      score += runPenalty(col);
    }
    // Rule 2: 2x2 blocks of same colour
    for (int y = 0; y < size - 1; y++) for (int x = 0; x < size - 1; x++)
      if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1])
        score += 3;
    // Rule 3: finder-like patterns 1011101 with 4-module light run either side
    for (int y = 0; y < size; y++) {
      boolean[] col = new boolean[size];
      for (int x = 0; x < size; x++) col[x] = m[x][y];
      score += finderPenalty(m[y]) + finderPenalty(col);
    }
    // Rule 4: proportion of dark modules
    int dark = 0;
    for (boolean[] row : m) for (boolean v : row) if (v) dark++;
    int total = size * size;
    int k = (int) Math.ceil(Math.abs(dark * 20L - total * 10L) / (double) total) - 1;
    if (k > 0) score += k * 10;
    return score;
  }
  static int runPenalty(boolean[] line) {
    int score = 0, run = 1;
    for (int i = 1; i <= line.length; i++) {
      if (i < line.length && line[i] == line[i - 1]) run++;
      else { if (run >= 5) score += 3 + (run - 5); run = 1; }
    }
    return score;
  }
  static int finderPenalty(boolean[] line) {
    int score = 0, n = line.length;
    for (int i = 0; i + 7 <= n; i++) {
      if (!(line[i] && !line[i + 1] && line[i + 2] && line[i + 3] && line[i + 4]
          && !line[i + 5] && line[i + 6])) continue;
      boolean before = i >= 4 && !line[i - 1] && !line[i - 2] && !line[i - 3] && !line[i - 4];
      boolean after = i + 11 <= n && !line[i + 7] && !line[i + 8] && !line[i + 9] && !line[i + 10];
      if (before || after) score += 40;
    }
    return score;
  }
}
