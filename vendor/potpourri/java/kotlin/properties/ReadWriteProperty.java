package kotlin.properties;
import kotlin.reflect.KProperty;

public interface ReadWriteProperty<R, T> {
    T getValue(R receiver, KProperty<?> property);
    void setValue(R receiver, KProperty<?> property, T value);
}
