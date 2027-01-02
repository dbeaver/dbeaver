/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.ui.forms;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.swt.graphics.Font;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBIcon;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The builder for a control.
 */
public sealed interface UIControlBuilder<B extends UIControlBuilder<B>>
    permits UIControlBuilder.ButtonBuilder, UIControlBuilder.ComboBuilder, UIControlBuilder.ControlBuilder, UIControlBuilder.LabelBuilder,
    UIControlBuilder.LinkBuilder, UIControlBuilder.TextBuilder, UIControlBuilderImpl, UIPanelBuilder {

    @NotNull
    B visible(@NotNull UIObservable<Boolean> value);

    @NotNull
    default B visible(boolean value) {
        return visible(UIObservable.of(value));
    }

    @NotNull
    B enabled(@NotNull UIObservable<Boolean> value);

    @NotNull
    default B enabled(boolean value) {
        return enabled(UIObservable.of(value));
    }

    @NotNull
    B font(@NotNull UIObservable<Font> value);

    @NotNull
    default B font(@NotNull Font value) {
        return font(UIObservable.of(value, Font.class));
    }

    @NotNull
    B tooltip(@NotNull UIObservable<String> value);

    @NotNull
    default B tooltip(@NotNull String value) {
        return tooltip(UIObservable.of(value));
    }

    /**
     * The control becomes resizable and occupies all available
     * <i>horizontal</i> space. For multiple resizable controls, the
     * extra space is equally divided between them.
     *
     * @return this builder
     * @deprecated use {@link #grow(UIGrowX)} instead
     */
    @Deprecated
    @NotNull
    default B grow() {
        return grow(UIGrowX.ALWAYS);
    }

    @NotNull
    B grow(@NotNull UIGrowX x, @NotNull UIGrowY y);

    @NotNull
    B grow(@NotNull UIGrowX x);

    @NotNull
    B grow(@NotNull UIGrowY y);

    @NotNull
    B align(@NotNull UIAlignX x, @NotNull UIAlignY y);

    @NotNull
    B align(@NotNull UIAlignX x);

    @NotNull
    B align(@NotNull UIAlignY y);

    @NotNull
    B hint(int width, int height);

    @NotNull
    B accept(@NotNull Consumer<? super B> consumer);

    /**
     * The builder for a label control.
     */
    sealed interface LabelBuilder extends UIControlBuilder<LabelBuilder> permits UIControlBuilderImpl.LabelBuilderImpl {
        @NotNull
        LabelBuilder text(@Nullable UIObservable<String> text);

        @NotNull
        default LabelBuilder text(@Nullable String text) {
            return text(text != null ? UIObservable.of(text) : null);
        }

        @NotNull
        LabelBuilder image(@Nullable UIObservable<DBIcon> image);

        @NotNull
        default LabelBuilder image(@Nullable DBIcon image) {
            return image(image != null ? UIObservable.of(image, DBIcon.class) : null);
        }

        /**
         * Enables automatic text wrapping for this label.
         * <p>
         * Requires the label to either have a fixed width (e.g. via {@link #hint(int, int)}) or
         * by making it resizable (e.g. via {@link #grow()}).
         */
        @NotNull
        LabelBuilder wrap();
    }

    /**
     * The builder for a link control.
     */
    sealed interface LinkBuilder extends UIControlBuilder<LinkBuilder> permits UIControlBuilderImpl.LinkBuilderImpl {
    }

    /**
     * The builder for a text control.
     */
    sealed interface TextBuilder<T> extends UIControlBuilder<TextBuilder<T>> permits UIControlBuilderImpl.TextBuilderImpl {
        /** Controls user editing without disabling selection or model-to-widget updates. */
        @NotNull
        TextBuilder<T> editable(@NotNull UIObservable<Boolean> value);

        @NotNull
        default TextBuilder<T> editable(boolean value) {
            return editable(UIObservable.of(value));
        }

        @NotNull
        TextBuilder<T> message(@NotNull UIObservable<String> value);

        @NotNull
        TextBuilder<T> toModel(
            @NotNull Function<? super String, IStatus> afterGetValidator,
            @NotNull Function<? super String, ? extends T> targetToModelConverter
        );

        @NotNull
        TextBuilder<T> fromModel(
            @NotNull Function<? super T, String> modelToTargetConverter
        );
    }

    /**
     * The builder for a button control.
     */
    sealed interface ButtonBuilder extends UIControlBuilder<ButtonBuilder> permits UIControlBuilderImpl.ButtonBuilderImpl {
        @NotNull
        ButtonBuilder selected(@NotNull UIObservable<Boolean> binding);
    }

    /**
     * The builder for a combo control.
     */
    sealed interface ComboBuilder<T> extends UIControlBuilder<ComboBuilder<T>> permits UIControlBuilderImpl.ComboBuilderImpl {
    }

    /**
     * The builder for a generic control (e.g. a custom control created by a client code).
     */
    sealed interface ControlBuilder extends UIControlBuilder<ControlBuilder> permits UIControlBuilderImpl.ControlBuilderImpl {
    }
}
