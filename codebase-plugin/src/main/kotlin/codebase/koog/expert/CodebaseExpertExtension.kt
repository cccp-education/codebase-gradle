package codebase.koog.expert

import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

public abstract class CodebaseExpertExtension {
    public abstract val domains: ListProperty<String>
    public abstract val anonymizeEndpoints: Property<Boolean>
    public abstract val outputFile: Property<String>
}
