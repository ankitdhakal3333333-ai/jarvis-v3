 public class MemoryManager {
    private static final int MAX_MEMORY = 1024 * 1024; // 1MB
    private byte[] buffer = new byte[MAX_MEMORY];
    private int position = 0;

    public void write(byte[] data) throws IOException {
        if (position + data.length > MAX_MEMORY) {
            throw new IOException("Memory overflow");
        }
        System.arraycopy(data, 0, buffer, position, data.length);