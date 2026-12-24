/*
 * Copyright (c) 2018, Daniel Gultsch All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or
 * other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package eu.siacs.conversations.ui.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;
import android.text.Editable;
import android.text.Spanned;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import eu.siacs.conversations.entities.MarkupSpan.Editor;
import eu.siacs.conversations.xmpp.markup.MessageMarkup.Type;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import eu.siacs.conversations.R;
import eu.siacs.conversations.ui.widget.EditMessage;

public class EditMessageActionModeCallback implements ActionMode.Callback {

    private final EditMessage editMessage;
    private final ClipboardManager clipboardManager;
    private final Runnable onFormat;

    public EditMessageActionModeCallback(EditMessage editMessage, Runnable onFormat) {
        this.editMessage = editMessage;
        this.onFormat = onFormat;
        this.clipboardManager =
                (ClipboardManager)
                        editMessage.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
    }

    @Override
    public boolean onCreateActionMode(final ActionMode mode, final Menu menu) {
        if (editMessage.hasSelection()) {
            menu.add(Menu.NONE, R.id.markup_format, 0, R.string.markup_format);
            return true;
        }
        final MenuInflater inflater = mode.getMenuInflater();
        inflater.inflate(R.menu.edit_message_actions, menu);
        final MenuItem pasteAsQuote = menu.findItem(R.id.paste_as_quote);
        final ClipData primaryClip = clipboardManager.getPrimaryClip();
        if (primaryClip != null && primaryClip.getItemCount() > 0) {
            final String mimeType;
            try {
                mimeType = primaryClip.getDescription().getMimeType(0);
            } catch (final Exception e) {
                pasteAsQuote.setVisible(false);
                return true;
            }
            pasteAsQuote.setVisible(
                    mimeType.startsWith("text/")
                            && !TextUtils.isEmpty(primaryClip.getItemAt(0).getText()));
        } else {
            pasteAsQuote.setVisible(false);
        }
        return true;
    }

    @Override
    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
        return false;
    }

    @Override
    public boolean onActionItemClicked(final ActionMode mode, final MenuItem item) {
        if (item.getItemId() == R.id.markup_format) {
            int start = Math.min(editMessage.getSelectionStart(), editMessage.getSelectionEnd());
            int end = Math.max(editMessage.getSelectionStart(), editMessage.getSelectionEnd());
            mode.finish();
            if (start < 0 || start >= end) return true;
            Type[] types = {Type.STRONG, Type.EMPHASIS, Type.DELETED, Type.CODE, Type.CODE_BLOCK,
                    Type.QUOTE, Type.LIST_ITEM, Type.LIST_ITEM_ORDERED, null};
            new AlertDialog.Builder(editMessage.getContext()).setTitle(R.string.markup_format)
                    .setItems(R.array.markup_options, (dialog, index) -> {
                        Type type = types[index];
                        if (type == Type.CODE_BLOCK) {
                            EditText input = new EditText(editMessage.getContext());
                            input.setSingleLine();
                            input.setHint(R.string.markup_language);
                            new AlertDialog.Builder(editMessage.getContext()).setView(input)
                                    .setTitle(R.string.markup_language)
                                    .setNegativeButton(R.string.cancel, null)
                                    .setPositiveButton(R.string.ok, (d, w) -> {
                                        String language = input.getText().toString().trim();
                                        format(start, end, type, language.isEmpty() ? null : language);
                                    }).show();
                        } else {
                            format(start, end, type, null);
                        }
                    }).show();
            return true;
        }
        if (item.getItemId() == R.id.paste_as_quote) {
            final ClipData primaryClip = clipboardManager.getPrimaryClip();
            if (primaryClip != null && primaryClip.getItemCount() > 0) {
                editMessage.insertAsQuote(primaryClip.getItemAt(0).getText().toString());
                return true;
            }
        }
        return false;
    }

    @Override
    public void onDestroyActionMode(ActionMode mode) {}

    private void format(int start, int end, Type type, String argument) {
        Editable text = editMessage.getEditableText();
        if (end > text.length()) return;
        for (Editor old : text.getSpans(start, end, Editor.class)) {
            int left = text.getSpanStart(old), right = text.getSpanEnd(old);
            if (type != null && type != old.type && !(type.list() && old.type.list())) {
                if (type.inline() || old.type.inline() || (start >= left && end <= right)
                        || (left >= start && right <= end)) continue;
            }
            if (type == Type.QUOTE && left <= start && end <= right && (start != left || end != right)) continue;
            text.removeSpan(old);
            if (left < start) text.setSpan(new Editor(old.type, old.argument), left, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (right > end) text.setSpan(new Editor(old.type, old.argument), end, right, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (type != null) text.setSpan(new Editor(type, argument), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        onFormat.run();
    }
}
