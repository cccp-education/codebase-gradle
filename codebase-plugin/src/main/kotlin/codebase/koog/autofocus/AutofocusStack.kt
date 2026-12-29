package codebase.koog.autofocus

public class AutofocusStack {
    private val stack = ArrayDeque<AutofocusLevel>()

    public fun push(level: AutofocusLevel) {
        stack.addLast(level)
    }

    public fun pop(): AutofocusLevel {
        if (stack.isEmpty()) throw IllegalStateException("AutofocusStack underflow: pop() called on empty stack")
        return stack.removeLast()
    }

    public fun currentLevel(): AutofocusLevel? = stack.lastOrNull()

    public fun isEmpty(): Boolean = stack.isEmpty()

    public fun size(): Int = stack.size

    public fun clear() {
        stack.clear()
    }
}
