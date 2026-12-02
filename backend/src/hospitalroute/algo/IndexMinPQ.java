package hospitalroute.algo;

/**
 * Indexed binary min-heap (as in Sedgewick &amp; Wayne, "Algorithms", 4th ed.) with decrease-key.
 * Elements are vertex ids 0..n-1, each with a double key.
 *
 *  insert / decreaseKey / delMin : O(log n)
 *  contains / isEmpty / minKey   : O(1)
 *
 * pq[1..size] is the heap of vertex ids, qp[v] is the position of v in pq (or -1).
 */
public final class IndexMinPQ {
    private final int[] pq, qp;
    private final double[] key;
    private int size;

    public IndexMinPQ(int n) {
        pq = new int[n + 1];
        qp = new int[n];
        key = new double[n];
        java.util.Arrays.fill(qp, -1);
    }

    public boolean isEmpty() { return size == 0; }
    public int size() { return size; }
    public boolean contains(int v) { return qp[v] != -1; }
    public double minKey() { return key[pq[1]]; }

    public void insert(int v, double k) {
        size++;
        qp[v] = size; pq[size] = v; key[v] = k;
        swim(size);
    }

    public void decreaseKey(int v, double k) {
        key[v] = k;
        swim(qp[v]);
    }

    /** insert if absent, otherwise decrease key */
    public void push(int v, double k) {
        if (contains(v)) decreaseKey(v, k); else insert(v, k);
    }

    public int delMin() {
        int min = pq[1];
        exch(1, size--);
        sink(1);
        qp[min] = -1;
        return min;
    }

    private boolean greater(int i, int j) { return key[pq[i]] > key[pq[j]]; }

    private void exch(int i, int j) {
        int t = pq[i]; pq[i] = pq[j]; pq[j] = t;
        qp[pq[i]] = i; qp[pq[j]] = j;
    }

    private void swim(int k) {
        while (k > 1 && greater(k / 2, k)) { exch(k, k / 2); k /= 2; }
    }

    private void sink(int k) {
        while (2 * k <= size) {
            int j = 2 * k;
            if (j < size && greater(j, j + 1)) j++;
            if (!greater(k, j)) break;
            exch(k, j);
            k = j;
        }
    }
}
