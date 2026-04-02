#!/usr/bin/env bash
# set -x            # Enable debug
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
_VERBOSE_EXPLICIT=0

# Places to store and find things
DOWNLOADED_LOGS=/home/mat/server-logs
LOGFILE=/home/mat/logs/$(date +"%Y-%m-%d")-get-logs.log
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$PROJECT_DIR/target/s4apps-1.0.0.jar"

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
	# Allows us to run a command and optionally suppress the output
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
			echo "  --import      import the files (calls ProcessLog)."
			echo "  --rebuild     rebuild the ignore flags (calls Rebuild)."
			echo "  --check       check the sanity of the database (calls Check)."
			echo "  --delete-old  delete rows older than 180 days (calls DeleteOld)."
			echo "  --load-crm    load click data into EspoCRM (calls ProcessClicks)."
			echo "  --verbose     write output to screen (default, mutually exclusive with --quiet)."
			echo "  --quiet       suppress all output (mutually exclusive with --verbose)."
			echo "  --log         append output to log file (independent of --quiet/--verbose)."
			echo "  --help | -?"
			echo -e "\nNotes:"
			echo "1. If you change the ignore or delete data then all new data will be correct but"
			echo "   you need to run the rebuild to have old data updated."
			echo "2. If you remove rows from the delete data then the deleted records will be re-imported"
			echo "   as far back as the logs go.  Records that are older than the logs but < 180 days will"
			echo "   will not be re-created."
			exit 0
			;;
		--download)   DOWNLOAD=1 ;;
		--import)     IMPORT=1 ;;
		--rebuild)    REBUILD=1 ;;
		--check)      CHECK=1 ;;
		--delete-old) DELETE_OLD=1 ;;
		--load-crm)   LOAD_CRM=1 ;;
		--verbose)    _VERBOSE_EXPLICIT=1 ;;
		--quiet)      QUIET=1 ;;
		--log)        LOG=1 ;;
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

if [ ! -d "$DOWNLOADED_LOGS" ]; then
	log_err "Missing log dir of $DOWNLOADED_LOGS"
	exit 1
fi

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
	run "$PROJECT_DIR/run.sh" -v --database *
fi

if [ ${REBUILD} -eq "1" ]; then
	log_msg "************************"
	log_msg "Rebuilding ignore flags"
	run java -cp "$JAR" com.s4apps.processlog.Rebuild
fi

if [ ${CHECK} -eq "1" ]; then
	log_msg "************************"
	log_msg "Checking database sanity"
	run java -cp "$JAR" com.s4apps.processlog.Check
fi

if [ ${DELETE_OLD} -eq "1" ]; then
	log_msg "************************"
	log_msg "Deleting old rows"
	run java -cp "$JAR" com.s4apps.processlog.DeleteOld
fi

if [ ${LOAD_CRM} -eq "1" ]; then
	log_msg "************************"
	log_msg "Loading CRM data into ESPO"
	run "$PROJECT_DIR/run-lead-manager.sh" --info --start $( date -d "1 week ago" +"%Y-%m-%d" )
fi
