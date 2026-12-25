package cn.sux1ng.client.value;

public class ModeValue extends Value<String> {
    private String[] modes; // 所有的可用模式

    public ModeValue(String name, String current, String[] modes) {
        super(name, current);
        this.modes = modes;
    }

    public String[] getModes() {
        return modes;
    }

    public void setModes(String[] nextModes) {
        if (nextModes == null || nextModes.length == 0) return;
        this.modes = nextModes.clone();
        String cur = getValue();
        for (String mode : this.modes) {
            if (mode.equals(cur)) return;
        }
        super.setValue(this.modes[0]);
    }

    @Override
    public void setValue(String value) {
        for (String mode : modes) {
            if (mode.equals(value)) {
                super.setValue(value);
                return;
            }
        }
    }

    // 切换到下一个模式
    public void cycle() {
        String current = getValue();
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(current)) {
                String nextMode = (i == modes.length - 1) ? modes[0] : modes[i + 1];
                setValue(nextMode);
                return;
            }
        }
        if (modes.length > 0) setValue(modes[0]);
    }

    // 判断当前是不是某个模式(简便方法)
    public boolean is(String modeName) {
        return getValue().equalsIgnoreCase(modeName);
    }
}
