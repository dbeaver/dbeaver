#!/usr/bin/env sh

set -e

###############################################################################
# Function Definitions
###############################################################################

# Get the directory where the script is located
# Returns: Absolute path to script directory
SCRIPT_DIR="$(realpath "$(dirname "$0")")"

# Function: log
# Purpose: Provides consistent logging format with timestamps
# Arguments:
#   $1 - Message to log
log() {
    echo "[$(date +'%Y-%m-%d %H:%M:%S')] $1"
}

# Function: command_exists
# Purpose: Checks if a required command is available
# Arguments:
#   $1 - Command to check
# Returns:
#   0 if command exists, 1 if it doesn't
command_exists() {
    command -v "$1" >/dev/null 2>&1
}

clone_dependencies() {
    [ -f "$1/project.deps" ] || return 0

    while IFS= read -r dependency || [ -n "$dependency" ]; do
        dependency=${dependency#"${dependency%%[![:space:]]*}"}
        dependency=${dependency%"${dependency##*[![:space:]]}"}
        case "$dependency" in
            ''|'#'*) continue ;;
        esac
        case "$visited_dependencies" in
            *" $dependency "*) continue ;;
        esac
        visited_dependencies="$visited_dependencies$dependency "

        dependency_dir="$WORKSPACE_DIR/$dependency"
        if git_prefix=$(git -C "$dependency_dir" rev-parse --show-prefix 2>/dev/null) &&
            [ -z "$git_prefix" ]; then
            log "$dependency repository already exists at $dependency_dir"
        else
            log "Cloning $dependency repository..."
            dependency_url="https://github.com/dbeaver/$dependency.git"
            if [ "$dependency" = datadam-api ]; then
                if [ -n "${DATADAM_API_REF:-}" ]; then
                    git clone --depth 1 --branch "$DATADAM_API_REF" "$dependency_url" "$dependency_dir"
                else
                    git clone --depth 1 "$dependency_url" "$dependency_dir"
                fi
            else
                git clone "$dependency_url" "$dependency_dir"
            fi
        fi

        clone_dependencies "$dependency_dir"
    done < "$1/project.deps"
}

###############################################################################
# Dependency Checks
###############################################################################

if ! command_exists 'git'; then
    log "Error: Git is required but not installed"
    log "Please install Git and try again"
    exit 1
fi

###############################################################################
# Path Definitions and Validation
###############################################################################

# Define paths relative to the script location
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
WORKSPACE_DIR="$(dirname "$PROJECT_DIR")"
DBEAVER_COMMON_DIR="${WORKSPACE_DIR}/dbeaver-common"
PRODUCT_DIR="${PROJECT_DIR}/product"
AGGREGATE_DIR="${PRODUCT_DIR}/aggregate"

# Simple check for product directory
if [ ! -d "$PRODUCT_DIR" ]; then
    log "Error: Product directory not found at $PRODUCT_DIR"
    exit 1
fi

###############################################################################
# Repository Dependencies
###############################################################################

visited_dependencies=" $(basename "$PROJECT_DIR") "
clone_dependencies "$PROJECT_DIR"

###############################################################################
# Build Process
###############################################################################

# Execute Maven build
log "Starting Maven build..."

"$DBEAVER_COMMON_DIR/mvnw" clean install -Pproduct-dbeaver-ce,product-dbeaver-eclipse-ce,appstore,eclipse-babel -T 1C -f "$AGGREGATE_DIR"

log "Build completed successfully"
