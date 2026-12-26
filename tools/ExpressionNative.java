package app.absentmotion.model;

import java.nio.charset.StandardCharsets;

// Executes the exact JNI library on the Linux runner, without an emulator or credentials.
public class ExpressionNative {
    native byte[] rewrite(byte[] source);
    native byte[] render(Object reader, byte[] input, byte[] times);
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    public byte[] read(int index, double t) { return bytes("[10,20,0]"); }

    public byte[] pixels(int index,double t,double x,double y,double rx,double ry,boolean post) {
        return bytes(index == 1 && t == 0.5 && x == 3 && y == 7 && rx == 1 && ry == 2 && post
            ? "[0.25,0.5,1,1]" : "null");
    }

    private String frame(String code) {
        var js = new String(rewrite(bytes(code)), StandardCharsets.UTF_8)
            .replace("\\", "\\\\").replace("\"", "\\\"").replace("\n","\\n");
        String scene = """
            [{"name":"Main","fps":30,"layers":[{"id":"90123456789012345","name":"Label","effects":[],"tracks":[
              {"path":"transform.position","index":1,"kind":"number","uid":1,"times":[],"keys":[],"script":"%s"}
            ]}]}]
            """.formatted(js);
        byte[] result = render(this,bytes(scene),bytes("[0.5]"));
        return result == null ? "" : new String(result,StandardCharsets.UTF_8);
    }
    private static void require(boolean ok,String msg) { if (!ok) throw new AssertionError(msg); }
    public static void main(String[] args) {
        System.loadLibrary("amexpr");
        var vm = new ExpressionNative();
        String vector = vm.frame("value + [time*10,-2,0]");
        require(vector.contains("[15,18,0]"),"vector arithmetic " + vector);
        String noise = vm.frame("wiggle(3,25)");
        require(noise.contains("value") && noise.equals(vm.frame("wiggle(3,25)")),"noise " + noise);
        require(vm.frame("sampleImage([3,7],[1,2]).slice(0,3)").contains("[0.25,0.5,1]"),"pixel sampling");
        require(vm.frame("valueAtTime(0.1)").contains("[10,20,0]"),"key sampling");
        require(!vm.frame("while(true) {}").contains("\"value\":"),"timeout");
        require(vm.frame("value").contains("[10,20,0]"),"recovery");
    }
}
