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

// Build native SWT text ranges directly. Never mount notebook markup in the browser DOM.
function notebookPreview(source) {
    const spans = [], tables = [], quotes = [];
    let text = '', quoteDepth = 0, depth = 0, script = 0, keyboard = false, inTable = false;

    function append(value, style) {
        const { heading = 0, bold = false, italic = false, strike = false, link = null } = style;
        const code = !!style.code || keyboard;
        if (inTable) value = value.replace(/[\t\n]/g, ' ');
        if (value && (heading || bold || italic || code || strike || script || link)) {
            spans.push({start: text.length, length: value.length, heading, bold, italic, code, strike, script, link});
        }
        text += value;
    }

    function html(token, style) {
        switch (token.text.toLowerCase()) {
            case '<kbd>': keyboard = true; break;
            case '</kbd>': keyboard = false; break;
            case '<sub>': script = -1; break;
            case '<sup>': script = 1; break;
            case '</sub>': case '</sup>': script = 0; break;
            case '<br>': case '<br/>': case '<br />': text += inTable ? ' ' : '\n'; break;
            default: append(token.text.replace(/\n$/, ''), {...style, code: true});
        }
    }

    function table(token, style) {
        const start = text.length;
        inTable = true;
        const rows = [token.header, ...token.rows].map((row, i) => {
            if (i) text += '\n';
            return row.map(cell => {
                text += '\t';
                const start = text.length;
                render(cell.tokens, cell.header ? {...style, bold: true} : style);
                return {start, length: text.length - start, alignment: cell.align?.toUpperCase() ?? null};
            });
        });
        inTable = false;
        tables.push({start, rows});
    }

    function list(token, style) {
        token.items.forEach((item, i) => {
            if (i) text += token.loose ? '\n\n' : '\n';
            text += '    '.repeat(depth);
            text += item.task ? (item.checked ? '☑ ' : '☐ ') : token.ordered ? (token.start + i + '. ') : '• ';
            depth++;
            render(item.tokens, style, '\n');
            depth--;
        });
    }

    function render(tokens, style, separator = '') {
        let first = true;
        for (const token of tokens) {
            if (token.type === 'space') continue;
            if (!first) text += separator;
            first = false;
            switch (token.type) {
                case 'heading': render(token.tokens, {...style, heading: token.depth, bold: true}); break;
                case 'strong': render(token.tokens, {...style, bold: true}); break;
                case 'em': render(token.tokens, {...style, italic: true}); break;
                case 'del': render(token.tokens, {...style, strike: true}); break;
                case 'link': render(token.tokens, {...style, link: token.href}); break;
                case 'image': text += '['; render(token.tokens, style); text += ']'; break;
                case 'blockquote': {
                    const start = text.length;
                    quoteDepth++;
                    render(token.tokens, {...style, italic: true}, '\n\n');
                    quotes.push({start, end: text.length, depth: quoteDepth});
                    quoteDepth--;
                    break;
                }
                case 'list': list(token, style); break;
                case 'table': table(token, style); break;
                case 'html': html(token, style); break;
                case 'br': text += inTable ? ' ' : '\n'; break;
                case 'hr': text += '────────────'; break;
                case 'code': case 'codespan': append(token.text, {...style, code: true}); break;
                default:
                    if (token.tokens) render(token.tokens, style);
                    else append((token.text ?? '').replace(/\n/g, ' '), style);
            }
        }
    }

    try {
        render(marked.lexer(source), {}, '\n\n');
        return {text, spans, tables, quotes};
    } catch {
        // One malformed cell must not discard the rest of the batch.
        return {text: source, spans: [], tables: [], quotes: []};
    }
}
