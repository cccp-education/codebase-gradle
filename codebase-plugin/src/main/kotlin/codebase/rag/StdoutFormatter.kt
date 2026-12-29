package codebase.rag

public object StdoutFormatter {
    public fun section(
        tag: Tag,
        content: String,
    ) {
        println("$tag $content")
    }

    public fun ctx(content: String): Unit = section(Tag.CTX, content)

    public fun plan(content: String): Unit = section(Tag.PLAN, content)

    public fun result(content: String): Unit = section(Tag.RESULT, content)

    public fun error(content: String): Unit = section(Tag.ERROR, content)

    public fun log(
        ctx: String,
        plan: String,
        result: String,
    ) {
        ctx(ctx)
        plan(plan)
        result(result)
    }

    public fun banner(title: String) {
        val bar = "═".repeat(title.length + 6)
        println(bar)
        println("  $title")
        println(bar)
        println()
    }

    public fun separator(): Unit = println("─".repeat(60))

    @JvmInline
    public value class Tag(
        public val label: String,
    ) {
        override fun toString(): String = "[$label]"

        public companion object {
            public val CTX: Tag = Tag("CTX")
            public val PLAN: Tag = Tag("PLAN")
            public val RESULT: Tag = Tag("RESULT")
            public val ERROR: Tag = Tag("ERROR")
        }
    }
}
