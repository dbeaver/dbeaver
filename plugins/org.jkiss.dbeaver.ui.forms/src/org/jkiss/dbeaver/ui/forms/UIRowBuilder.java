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

import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.forms.widgets.ExpandableComposite;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.ui.ShellUtils;

import java.text.NumberFormat;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The builder for a row inside a panel.
 */
public sealed interface UIRowBuilder permits UIRowBuilderImpl {
    @NotNull
    static <T> Consumer<T> identityConsumer() {
        return t -> {/* does nothing */};
    }

    @NotNull
    UIRowBuilder enabled(@NotNull UIObservable<Boolean> binding);

    @NotNull
    UIRowBuilder visible(@NotNull UIObservable<Boolean> binding);

    @NotNull
    UIRowBuilder panel(@NotNull Consumer<? super UIPanelBuilder> handler);

    /**
     * Groups a row of controls with a description below it. The description is
     * indented and follows the row's enabled and visible state.
     */
    @NotNull
    default UIRowBuilder withHint(@NotNull String hint, @NotNull Consumer<? super UIRowBuilder> handler) {
        return panel(pb -> pb
            .margins(0, 0)
            .spacing(0, 2)
            .align(UIAlignX.FILL)
            .grow(UIGrowX.ALWAYS)
            .row(handler)
            .indent(p -> p.row(rb -> rb.control(parent -> new HintLabel(parent, hint), cb -> cb
                .align(UIAlignX.FILL)
                .grow(UIGrowX.ALWAYS)))));
    }

    @NotNull
    default UIRowBuilder expandablePanel(@NotNull String text, boolean expanded, @NotNull Consumer<? super UIPanelBuilder> handler) {
        return expandablePanel(text, expanded, identityConsumer(), handler);
    }

    @NotNull
    UIRowBuilder expandablePanel(
        @NotNull String text,
        boolean expanded,
        @NotNull Consumer<ExpandableComposite> onExpansionChanged,
        @NotNull Consumer<? super UIPanelBuilder> handler
    );

    @NotNull
    UIRowBuilder titledPanel(@NotNull String text, @NotNull Consumer<? super UIPanelBuilder> handler);

    @NotNull
    UIRowBuilder scrolledPanel(boolean horizontal, boolean vertical, @NotNull Consumer<? super UIPanelBuilder> handler);

    @NotNull
    UIRowBuilder label(@NotNull Consumer<? super UIControlBuilder.LabelBuilder> handler);

    @NotNull
    default UIRowBuilder label(@NotNull UIObservable<String> text) {
        return label(lb -> lb.text(text));
    }

    @NotNull
    default UIRowBuilder label(@NotNull String text) {
        return label(UIObservable.of(text));
    }

    @NotNull
    default UIRowBuilder infoLabel(@NotNull String text) {
        return infoLabel(UIObservable.of(text));
    }

    @NotNull
    default UIRowBuilder infoLabel(@NotNull UIObservable<String> text) {
        return infoLabel(text, identityConsumer());
    }

    @NotNull
    default UIRowBuilder infoLabel(@NotNull String text, @NotNull Consumer<? super UIControlBuilder.LabelBuilder> handler) {
        return infoLabel(UIObservable.of(text), handler);
    }

    /**
     * Adds a top-aligned info icon and a wrapping, horizontally growing text label in two adjacent cells.
     * Both labels follow the row's visible and enabled state. The handler customizes the text label.
     */
    @NotNull
    default UIRowBuilder infoLabel(
        @NotNull UIObservable<String> text,
        @NotNull Consumer<? super UIControlBuilder.LabelBuilder> handler
    ) {
        return label(lb -> lb.image(DBIcon.SMALL_INFO).align(UIAlignY.TOP))
            .label(lb -> lb.text(text)
                .wrap()
                .align(UIAlignX.FILL)
                .grow(UIGrowX.ALWAYS)
                .accept(handler));
    }

    @NotNull
    default UIRowBuilder controlLabel(@NotNull UIObservable<String> text) {
        return label(text.map(t -> t + ":"));
    }

    @NotNull
    default UIRowBuilder controlLabel(@NotNull String text) {
        return label(text + ":");
    }

    @NotNull
    UIRowBuilder link(
        @NotNull UIObservable<String> text,
        @NotNull Consumer<SelectionEvent> onSelect,
        @NotNull Consumer<? super UIControlBuilder.LinkBuilder> handler
    );

    @NotNull
    default UIRowBuilder link(@NotNull UIObservable<String> text, @NotNull Consumer<SelectionEvent> onSelect) {
        return link(text, onSelect, identityConsumer());
    }

    @NotNull
    default UIRowBuilder link(@NotNull String text, @NotNull Consumer<SelectionEvent> onSelect) {
        return link(UIObservable.of(text), onSelect);
    }

    @NotNull
    default UIRowBuilder weblink(@NotNull UIObservable<String> text, @NotNull Consumer<? super UIControlBuilder.LinkBuilder> handler) {
        return link(text, e -> ShellUtils.launchProgram(e.text), handler);
    }

    @NotNull
    default UIRowBuilder weblink(@NotNull String text, @NotNull Consumer<? super UIControlBuilder.LinkBuilder> handler) {
        return link(UIObservable.of(text), e -> ShellUtils.launchProgram(e.text), handler);
    }

    @NotNull
    default UIRowBuilder weblink(@NotNull UIObservable<String> text) {
        return weblink(text, identityConsumer());
    }

    @NotNull
    default UIRowBuilder weblink(@NotNull String text) {
        return weblink(UIObservable.of(text));
    }

    @NotNull
    UIRowBuilder button(
        @NotNull UIObservable<String> text,
        @NotNull Consumer<SelectionEvent> onSelect,
        @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler
    );

    @NotNull
    default UIRowBuilder button(
        @NotNull String text,
        @NotNull Consumer<SelectionEvent> onSelect,
        @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler
    ) {
        return button(UIObservable.of(text), onSelect, handler);
    }

    @NotNull
    default UIRowBuilder button(
        @NotNull String text,
        @NotNull Consumer<SelectionEvent> onSelect
    ) {
        return button(text, onSelect, identityConsumer());
    }

    @NotNull
    UIRowBuilder radioButton(
        @NotNull UIObservable<String> text,
        @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler
    );

    @NotNull
    default UIRowBuilder radioButton(@NotNull String text, @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler) {
        return radioButton(UIObservable.of(text), handler);
    }

    @NotNull
    default UIRowBuilder radioButton(@NotNull String text, @NotNull UIObservable<Boolean> selected) {
        return radioButton(text, bb -> bb.selected(selected));
    }

    @NotNull
    default UIRowBuilder radioButton(@NotNull String text, @NotNull String tooltip, @NotNull UIObservable<Boolean> selected) {
        return radioButton(text, bb -> bb.tooltip(tooltip).selected(selected));
    }

    @NotNull
    UIRowBuilder checkBox(@NotNull UIObservable<String> text, @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler);

    @NotNull
    default UIRowBuilder checkBox(@NotNull String text, @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler) {
        return checkBox(UIObservable.of(text), handler);
    }

    @NotNull
    default UIRowBuilder checkBox(
        @NotNull String text,
        @NotNull String hint,
        @NotNull Consumer<? super UIControlBuilder.ButtonBuilder> handler
    ) {
        return withHint(hint, rb -> rb.checkBox(text, handler));
    }

    @NotNull
    default UIRowBuilder checkBox(@NotNull UIObservable<String> text, @NotNull UIObservable<Boolean> selected) {
        return checkBox(text, bb -> bb.selected(selected));
    }

    @NotNull
    default UIRowBuilder checkBox(@NotNull String text, @NotNull UIObservable<Boolean> selected) {
        return checkBox(text, bb -> bb.selected(selected));
    }

    @NotNull
    default UIRowBuilder checkBox(@NotNull String text, @NotNull String tooltip, @NotNull UIObservable<Boolean> selected) {
        return checkBox(text, bb -> bb.tooltip(tooltip).selected(selected));
    }

    @NotNull
    <T> UIRowBuilder textField(@NotNull UIObservable<T> binding, @NotNull Consumer<? super UIControlBuilder.TextBuilder<T>> handler);

    @NotNull
    default <T> UIRowBuilder textField(@NotNull UIObservable<T> binding) {
        return textField(binding, identityConsumer());
    }

    @NotNull
    <T> UIRowBuilder passwordField(@NotNull UIObservable<T> binding, @NotNull Consumer<? super UIControlBuilder.TextBuilder<T>> handler);

    @NotNull
    default <T> UIRowBuilder passwordField(@NotNull UIObservable<T> binding) {
        return passwordField(binding, identityConsumer());
    }

    @NotNull
    default UIRowBuilder intTextField(
        @NotNull UIObservable<? super Integer> binding,
        @NotNull Consumer<? super UIControlBuilder.TextBuilder<? super Integer>> handler
    ) {
        var format = NumberFormat.getIntegerInstance();
        format.setGroupingUsed(false);

        return textField(binding, tb -> {
            handler.accept(tb);
            tb.toModel(UIValidators::validateInteger, Integer::valueOf);
            tb.fromModel(value -> value == null ? "" : format.format(value));
        });
    }

    @NotNull
    default UIRowBuilder intTextField(@NotNull UIObservable<? super Integer> binding) {
        return intTextField(binding, identityConsumer());
    }

    @NotNull
    <T> UIRowBuilder comboBox(
        @NotNull UIObservableList<? extends T> items,
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter,
        @NotNull Consumer<? super UIControlBuilder.ComboBuilder<T>> handler
    );

    @NotNull
    default <T> UIRowBuilder comboBox(
        @NotNull UIObservableList<? extends T> items,
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter
    ) {
        return comboBox(items, binding, converter, identityConsumer());
    }

    @NotNull
    default <T> UIRowBuilder comboBox(
        @NotNull List<? extends T> items,
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter,
        @NotNull Consumer<? super UIControlBuilder.ComboBuilder<T>> handler
    ) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Collection doesn't have any elements");
        }
        return comboBox(
            UIObservableList.copyOf(items, binding.type()),
            binding,
            converter,
            handler
        );
    }

    @NotNull
    default <T> UIRowBuilder comboBox(
        @NotNull List<? extends T> items,
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter
    ) {
        return comboBox(items, binding, converter, identityConsumer());
    }

    @NotNull
    default UIRowBuilder comboBox(
        @NotNull List<? extends String> items,
        @NotNull UIObservable<? super String> binding
    ) {
        return comboBox(items, binding, Object::toString, identityConsumer());
    }

    @NotNull
    default <T extends Enum<T>> UIRowBuilder comboBox(
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter,
        @NotNull Consumer<? super UIControlBuilder.ComboBuilder<T>> handler
    ) {
        return comboBox(
            List.of(binding.type().getEnumConstants()),
            binding,
            converter,
            handler
        );
    }

    @NotNull
    default <T extends Enum<T>> UIRowBuilder comboBox(
        @NotNull UIObservable<T> binding,
        @NotNull Function<? super T, String> converter
    ) {
        return comboBox(binding, converter, identityConsumer());
    }

    @NotNull
    UIRowBuilder control(
        @NotNull Function<Composite, Control> factory,
        @NotNull Consumer<? super UIControlBuilder.ControlBuilder> handler
    );

    @NotNull
    default UIRowBuilder control(@NotNull Function<Composite, Control> factory) {
        return control(factory, identityConsumer());
    }

    @NotNull
    default UIRowBuilder horizontalSpacer() {
        return label(lb -> lb.align(UIAlignX.FILL).grow(UIGrowX.ALWAYS));
    }

    @NotNull
    default UIRowBuilder verticalSpacer() {
        return label(lb -> lb.align(UIAlignY.FILL).grow(UIGrowY.ALWAYS));
    }
}
