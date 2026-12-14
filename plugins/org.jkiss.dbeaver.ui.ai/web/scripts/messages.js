function createContent(args) {
    const holder = document.createElement('p');

    const body = document.createElement('p');
    if (args.role === 'attachment') {
        body.innerHTML = createAttachmentCard(args);
    } else {
        const markdown = sanitizeHtml(marked.parse(args.content));
        body.innerHTML = parseSqlBlocks(markdown, args.id);
    }

    holder.appendChild(body);
    if (Array.isArray(args.images) && args.images.length > 0) {
        const images = document.createElement('div');
        images.className = 'message-images';
        args.images.forEach((image, index) => {
            const link = document.createElement('a');
            link.className = 'message-image';
            link.href = '#';
            link.title = image.name;
            link.setAttribute('role', 'button');
            link.tabIndex = -1;
            if (image.src) {
                link.appendChild(createImagePreview(image.src));
            } else {
                link.classList.add('message-image-failed');
            }
            const name = document.createElement('span');
            name.className = 'message-image-name';
            name.textContent = image.name;
            link.appendChild(name);
            link.addEventListener('click', event => {
                event.preventDefault();
                openImage(args.id, index);
            });
            images.appendChild(link);
        });
        holder.appendChild(images);
    }

    if (args.role == 'assistant' && typeof args.meta === 'object') {
        const meta = document.createElement('p');
        meta.className = 'message-meta'
        meta.innerText = formatMessageMeta(args.meta);

        setElementMeta(meta, args.meta);
        updateMessageMeta(meta);

        holder.appendChild(meta);
    }

    return holder;
}

let staticPreviewQueue = Promise.resolve();

function createImagePreview(source) {
    const preview = document.createElement('img');
    preview.alt = '';
    preview.loading = 'lazy';
    preview.decoding = 'async';
    preview.draggable = false;
    // formats with animation need the original image
    const isStatic = /\.(png|jpeg)$/.test(source);
    if (isStatic) {
        // a painted image stays decoded at full size
        preview.style.visibility = 'hidden';
    }
    preview.addEventListener('load', () => {
        preview.parentElement?.classList.add('message-image-loaded');
        if (isStatic) {
            staticPreviewQueue = staticPreviewQueue.then(() => replaceWithCanvas(preview))
                .catch(() => preview.style.visibility = 'visible');
        }
    }, { once: true });
    preview.addEventListener('error', () => {
        preview.parentElement?.classList.add('message-image-failed');
        preview.remove();
    }, { once: true });
    preview.src = source;
    return preview;
}

function replaceWithCanvas(preview) {
    preview.replaceWith(drawScaledImage(preview, 128 * devicePixelRatio));
    preview.src = '';
    // the next image is decoded after this one is released
    return new Promise(resolve => setTimeout(resolve));
}

function drawScaledImage(image, size) {
    const scale = Math.min(1, size / Math.max(image.naturalWidth, image.naturalHeight));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
    canvas.getContext('2d').drawImage(image, 0, 0, canvas.width, canvas.height);
    return canvas;
}

function loadImageThumbnail(args) {
    const image = new Image();
    let completed = false;
    const complete = source => {
        if (completed) {
            return;
        }
        completed = true;
        clearTimeout(timeout);
        image.onload = null;
        image.onerror = null;
        image.src = '';
        imageThumbnailLoaded(args.id, source);
    };
    const timeout = setTimeout(() => complete(''), args.timeout);
    image.onerror = () => complete('');
    image.onload = () => {
        try {
            complete(drawScaledImage(image, args.size).toDataURL('image/png'));
        } catch (error) {
            complete('');
        }
    };
    image.src = args.src;
}

function addMessage(args) {
    hideCenterText();

    const existingMessage = document.getElementById(args.id);
    if (existingMessage) {
        if (existingMessage.classList.contains('streaming')) {
            if (typeof args.content === 'string') {
                streamingMessages.set(args.id, args.content);
            } else {
                streamingMessages.set(args.id, escapeStreamedMarkdown(streamingMessages.get(args.id) || ''));
            }
            finalizeStreamingMessage(args.id, args.meta);
            return;
        }
        return;
    }

    if (args.role === 'assistant' && currentStreamingMessageId) {
        const streamingMessage = document.getElementById(currentStreamingMessageId);
        if (streamingMessage && streamingMessage.classList.contains('streaming')) {
            const finalContent = typeof args.content === 'string'
                ? args.content
                : escapeStreamedMarkdown(streamingMessages.get(currentStreamingMessageId) || '');

            streamingMessage.id = args.id;
            streamingMessages.set(args.id, finalContent);
            streamingMessages.delete(currentStreamingMessageId);
            currentStreamingMessageId = args.id;
            finalizeStreamingMessage(args.id, args.meta);
            return;
        }

        streamingMessages.delete(currentStreamingMessageId);
        currentStreamingMessageId = null;
    }

    const div = document.createElement('div');
    div.id = args.id;
    div.className = 'message ' + getClassName(args.role);

    if (args.role === 'error' || args.role === 'warning') {
        const icon = document.createElement('img');
        icon.className = 'message-type-icon';
        icon.src = args.icon;
        icon.alt = args.role;

        div.appendChild(icon);
    }

    div.appendChild(createContent(args));

    const userMessages = document.querySelectorAll('.message.right, .message.attachment');
    if (args.role === 'user' && userMessages.length > 0) {
        const iconsContainer = document.createElement('div');
        iconsContainer.className = 'message-icons-container';
        iconsContainer.appendChild(createCleanIcon(args.id));

        div.addEventListener('mouseenter', () => {
            iconsContainer.style.opacity = '1';
            iconsContainer.style.visibility = 'visible';
        });

        div.addEventListener('mouseleave', () => {
            iconsContainer.style.opacity = '0';
            iconsContainer.style.visibility = 'hidden';
        });

        div.appendChild(iconsContainer);

        setTimeout(() => {
            const offset = calculateIconsContainerOffset(div, iconsContainer);
            if (offset > 0) {
                iconsContainer.style.transform = `translateY(-${offset}px) translateX(-5px)`;
            }
        }, 0);
    }

    makeItemFocusable(div, args.role);
    appendChatNode(div);
    announceMessage(args.role, div);
}

function calculateIconsContainerOffset(messageDiv, iconsContainer) {
    const sqlActions = messageDiv.querySelectorAll('.sql-actions');

    if (sqlActions.length === 0) {
        return 0;
    }

    const lastSqlActions = sqlActions[sqlActions.length - 1];
    const sqlButtons = lastSqlActions.querySelectorAll('.sql-button');

    const iconsRect = iconsContainer.getBoundingClientRect();
    let maxOffset = 0;
    let hasCollision = false;

    sqlButtons.forEach(button => {
        const buttonRect = button.getBoundingClientRect();

        const horizontalOverlap = !(iconsRect.right < buttonRect.left || iconsRect.left > buttonRect.right);
        const verticalOverlap = !(iconsRect.bottom < buttonRect.top || iconsRect.top > buttonRect.bottom);

        if (horizontalOverlap && verticalOverlap) {
            hasCollision = true;
            const neededOffset = (iconsRect.bottom - buttonRect.top) + 10;
            maxOffset = Math.max(maxOffset, neededOffset);
        }
    });

    return hasCollision ? maxOffset : 0;
}

function removeMessage(args) {
    removeFunctionArtifacts(args.id);
    const el = document.getElementById(args.id);
    if (el) removeChatRow(el);
    streamingMessages.delete(args.id);
    if (currentStreamingMessageId === String(args.id)) {
        currentStreamingMessageId = null;
    }
    ensureBusyIndicator();
    updateAiNoticeVisibility();
}

function removeFunctionArtifacts(messageId) {
    const id = String(messageId);
    const confirmationPrefix = 'confirm-' + id + '-';
    document.querySelectorAll('.message.confirmation, .message.confirmation-result').forEach(el => {
        if (el.dataset.messageId === id || el.id.startsWith(confirmationPrefix)) {
            removeChatRow(el);
        }
    });
}


function removeChatRow(row) {
    const neighbor = row.previousElementSibling || row.nextElementSibling;
    row.remove();
    if (neighbor?.matches(FUNCTION_GROUP_ROWS)) {
        refreshFunctionGroup(neighbor);
    }
}
