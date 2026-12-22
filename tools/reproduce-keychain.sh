#!/bin/bash
# Temporarily require a password for DBeaver's login Keychain item on macOS.
# Run as the test user, with DBeaver closed. Keep this terminal open until restored.
set -euo pipefail

if [[ $# -gt 1 || ( $# -eq 1 && ${1:-} != --check ) ]]; then
    echo "Usage: $0 [--check]" >&2
    exit 2
fi
if [[ $(uname -s) != Darwin ]]; then
    echo "This test requires macOS and Xcode Command Line Tools." >&2
    exit 1
fi
if [[ ${1:-} != --check && ( $EUID == 0 || ! -t 0 || ! -t 1 ) ]]; then
    echo "Run interactively as the test user, without sudo." >&2
    exit 1
fi

umask 077
work=$(mktemp -d "${TMPDIR:-/tmp}/dbeaver-keychain.XXXXXXXX")
trap 'rm -rf "$work"' EXIT

# The security CLI cannot change just the decrypt ACL and preserve its trusted apps.
# Use the legacy Security APIs only for this file-based login Keychain item.
/usr/bin/xcrun clang -x c -Wall -Wextra -Werror -Wno-deprecated-declarations \
    -framework Security -framework CoreFoundation -o "$work/prompt" - <<'C'
#include <Security/Security.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>

static volatile sig_atomic_t stopping;

static void stop(int signalNumber) {
    stopping = signalNumber;
}

static void check(OSStatus status, const char *operation) {
    if (status != errSecSuccess) {
        fprintf(stderr, "%s failed (OSStatus %d).\n", operation, (int)status);
        exit(1);
    }
}

int main(int argc, char **argv) {
    if (argc != 2) return 2;
    const char service[] = "com.dbeaver.SecureStorage";
    const char account[] = "master-password";
    SecKeychainRef login;
    SecKeychainItemRef item;
    SecAccessRef access;
    check(SecKeychainOpen(argv[1], &login), "Open login Keychain");
    // Both password outputs are NULL: request the item reference only.
    OSStatus status = SecKeychainFindGenericPassword(login, sizeof(service)-1, service,
        sizeof(account)-1, account, NULL, NULL, &item);
    if (status == errSecItemNotFound) {
        fputs("No DBeaver login Keychain item. Sign in once from the IDE, quit and retry.\n", stderr);
        return 1;
    }
    check(status, "Find DBeaver item");
    check(SecKeychainItemCopyAccess(item, &access), "Read access settings");
    CFArrayRef entries = SecAccessCopyMatchingACLList(access, kSecACLAuthorizationDecrypt);
    if (!entries || CFArrayGetCount(entries) != 1) {
        fputs("Unexpected decrypt ACL. No changes made.\n", stderr);
        return 1;
    }
    SecACLRef acl = (SecACLRef)CFArrayGetValueAtIndex(entries, 0);
    CFArrayRef apps = NULL;
    CFStringRef label = NULL;
    SecKeychainPromptSelector flags;
    check(SecACLCopyContents(acl, &apps, &label, &flags), "Save original decrypt ACL");
    if (!label) {
        fputs("Cannot preserve the original ACL description. No changes made.\n", stderr);
        return 1;
    }
    CFArrayRef empty = CFArrayCreate(NULL, NULL, 0, &kCFTypeArrayCallBacks);
    if (!empty) return 1;

    puts("Temporarily require a password for com.dbeaver.SecureStorage in the login Keychain?");
    puts("Quit all DBeaver instances first. Keep this terminal open; restoration needs the running helper.");
    fputs("Continue [y/N]? ", stdout);
    fflush(stdout);
    char answer[16];
    if (!fgets(answer, sizeof(answer), stdin) || answer[0] != 'y' || answer[1] != '\n') return 0;

    struct sigaction action = {0};
    action.sa_handler = stop;
    sigemptyset(&action.sa_mask);
    sigaction(SIGINT, &action, NULL);
    sigaction(SIGTERM, &action, NULL);
    sigaction(SIGHUP, &action, NULL);
    signal(SIGPIPE, SIG_IGN);
    // Empty means always prompt. NULL would allow every application.
    check(SecACLSetContents(acl, empty, label, flags | kSecKeychainPromptRequirePassphase), "Prepare test ACL");
    if (stopping) return 1;
    check(SecKeychainItemSetAccess(item, access), "Apply test ACL");
    puts("Active. Start DBeaver from the IDE. If needed, sign in to DataDam.");
    puts("Choose Deny, then Retry, then Allow (not Always Allow).");
    puts("Quit DBeaver and press Enter here to restore the original access settings.");
    fflush(stdout);
    if (!stopping) (void)getchar();

    for (;;) {
        status = SecACLSetContents(acl, apps, label, flags);
        if (status == errSecSuccess) status = SecKeychainItemSetAccess(item, access);
        if (status == errSecSuccess) break;
        fprintf(stderr, "Restore failed (OSStatus %d). Press Enter to retry and approve the macOS prompt.\n", (int)status);
        clearerr(stdin);
        if (getchar() == EOF) {
            fputs("Restore access manually in Keychain Access for com.dbeaver.SecureStorage.\n", stderr);
            return 1;
        }
    }
    puts("Original DBeaver Keychain access settings restored.");
    return 0;
}
C

if [[ ${1:-} == --check ]]; then
    echo "Helper compiled. No Keychain changes made."
    exit 0
fi
"$work/prompt" "$HOME/Library/Keychains/login.keychain-db"
