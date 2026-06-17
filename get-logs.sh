#!/usr/bin/env bash
#set -x            # Enable debug
set -u              # Cause errors if variables accessed before set
set -e              # Stop as soon as there is an error
set -o pipefail     # Catch errors in pipes

# Flags to control what we do
DOWNLOAD=0
IMPORT=0
REBUILD=0
CHECK=0
DELETE_OLD=0
LOAD_CRM=0
QUIET=0
LOG=0
DEBUG=0
VERSION=0
_VERBOSE_EXPLICIT=0

# Places to store and find things
DOWNLOADED_LOGS=/home/mat/server-logs
LOGFILE=/home/mat/logs/$(date +"%Y-%m-%d")-get-logs.log
#
# This doesn't work if you symbolically link this file to be in the bin directory
#PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR=/home/mat/Projects/apache-log-management
RUN="$PROJECT_DIR/run.sh"

log_msg() {
	if [ ${QUIET} -eq "1" ] && [ ${LOG} -eq "0" ]; then
		return
	elif [ ${QUIET} -eq "1" ]; then
		echo "$*" >> "$LOGFILE"
	elif [ ${LOG} -eq "1" ]; then
		echo "$*" | tee -a "$LOGFILE"
	else
		echo "$*"
	fi
}

log_err() {
	echo "$*" >&2
	[ ${LOG} -eq "1" ] && echo "$*" >> "$LOGFILE"
}

run() {
	set +e
	if [ ${QUIET} -eq "1" ] && [ ${LOG} -eq "0" ]; then
		"$@" >/dev/null 2>&1
	elif [ ${QUIET} -eq "1" ]; then
		"$@" >> "$LOGFILE" 2>&1
	elif [ ${LOG} -eq "1" ]; then
		"$@" 2>&1 | tee -a "$LOGFILE"
	else
		"$@"
	fi
	EXIT_CODE=$?
	set -e
	if [ $EXIT_CODE -ne 0 ]; then
		log_err "Error running command: $*"
		exit 1
	fi
}

# If no parameters then set the default
if [ "$#" -eq 0 ]; then
	log_msg "Using default options --download --import --delete-old"
	DOWNLOAD=1
	IMPORT=1
	DELETE_OLD=1
fi

while [ "$#" -gt 0 ]; do
	case "$1" in
		-\? | --help)
			echo "Usage: $0 [options]"
			echo "The default options if none provided are:"
			echo "	--download --import --delete-old"
			echo
			echo "Options are:"
			echo "  --download    download log files from server."
			echo "  --import      import the files (logpipe import)."
			echo "  --rebuild     rebuild the ignore flags (logpipe rebuild)."
			echo "  --check       check the sanity of the database (logpipe check)."
			echo "  --delete-old  delete rows older than 180 days (logpipe delete-old)."
			echo "  --load-crm    load click data into EspoCRM (logpipe sync-crm)."
			echo "  --verbose     write output to screen (default, mutually exclusive with --quiet)."
			echo "  --quiet       suppress all output (mutually exclusive with --verbose)."
			echo "  --log         append output to log file (independent of --quiet/--verbose)."
			echo "  --debug       enable DEBUG level Java logging for all commands."
			echo "  --help | -?"
			echo -e "\nNotes:"
			echo "1. If you change the ignore or delete data then all new data will be correct but"
			echo "   you need to run --rebuild to have old data updated."
			echo "2. If you remove rows from the delete data then the deleted records will be re-imported"
			echo "   as far back as the logs go."
			exit 0
			;;
		--download)   DOWNLOAD=1 ;;
		--import)     IMPORT=1 ;;
		--rebuild)    REBUILD=1 ;;
		--check)      CHECK=1 ;;
		--delete-old) DELETE_OLD=1 ;;
		--load-crm)   LOAD_CRM=1 ;;
		--version)    VERSION=1 ;;
		--verbose)    _VERBOSE_EXPLICIT=1 ;;
		--quiet)      QUIET=1 ;;
		--log)        LOG=1 ;;
		--debug)      DEBUG=1 ;;
		*)
			log_err "Invalid option $1"
			log_err "Try '$0 --help' for more information"
			exit 1
			;;
	esac
	shift
done

if [ ${QUIET} -eq "1" ] && [ ${_VERBOSE_EXPLICIT} -eq "1" ]; then
	log_err "Error: --quiet and --verbose are mutually exclusive"
	exit 1
fi

if [ ${VERSION} -eq "1" ]; then
	"$RUN" version
	exit 0
fi

if [ ! -d "$DOWNLOADED_LOGS" ]; then
	log_err "Missing log dir of $DOWNLOADED_LOGS"
	exit 1
fi

# Passed as the first argument to run.sh so it can set JVM log level flags
DEBUG_FLAG=""
[ ${DEBUG} -eq "1" ] && DEBUG_FLAG="--debug"

cd ${DOWNLOADED_LOGS}

if [ ${DOWNLOAD} -eq "1" ]; then
	log_msg "************************"
	log_msg "Downloading files"
	( rm -fr * >/dev/null )
	log_msg "Directory cleared"
	log_msg "Getting new log files"
	scp u52081587@home273147721.1and1-data.host:logs/access* . > /dev/null 2>&1
	log_msg "Files downloaded"
	log_msg "Uncompressing files"
	gunzip *gz
	log_msg "Files uncompressed"
fi

if [ ${IMPORT} -eq "1" ]; then
	log_msg "************************"
	log_msg "Importing files"
	run "$RUN" $DEBUG_FLAG import -v *
fi

if [ ${REBUILD} -eq "1" ]; then
	log_msg "************************"
	log_msg "Rebuilding ignore flags"
	run "$RUN" $DEBUG_FLAG rebuild
fi

if [ ${CHECK} -eq "1" ]; then
	log_msg "************************"
	log_msg "Checking database sanity"
	run "$RUN" $DEBUG_FLAG check
fi

if [ ${DELETE_OLD} -eq "1" ]; then
	log_msg "************************"
	log_msg "Deleting old rows"
	run "$RUN" $DEBUG_FLAG delete-old
fi

if [ ${LOAD_CRM} -eq "1" ]; then
	log_msg "************************"
	log_msg "Loading CRM data into ESPO"
	run "$RUN" $DEBUG_FLAG sync-crm --start $( date -d "1 week ago" +"%Y-%m-%d" )
fi
