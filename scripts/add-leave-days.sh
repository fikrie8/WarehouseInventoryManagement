#!/bin/bash

if [ $# -lt 2 ]; then
    echo "Usage: add-leave-days.sh <extra_days> <username1> [username2 ...]"
    echo "Example: add-leave-days.sh 4 ahmad siti"
    exit 1
fi

EXTRA_DAYS=$1
shift

if ! [[ "$EXTRA_DAYS" =~ ^[0-9]+$ ]]; then
    echo "Error: <extra_days> must be a positive number."
    exit 1
fi

USER_LIST=""
for USER in "$@"; do
    CLEAN_USER=$(echo "$USER" | tr -d "'")
    if [ -z "$USER_LIST" ]; then
        USER_LIST="'$CLEAN_USER'"
    else
        USER_LIST="$USER_LIST,'$CLEAN_USER'"
    fi
done

echo "Adding $EXTRA_DAYS annual leave day(s) to: $USER_LIST ..."

mysql -h "$AUTH_DB_HOST" -u "$AUTH_DB_USERNAME" -p"$AUTH_DB_PASSWORD" "$AUTH_DB_NAME" <<EOF
UPDATE users
SET annual_leave_balance = annual_leave_balance + $EXTRA_DAYS
WHERE username IN ($USER_LIST);

SELECT id, username, role, annual_leave_balance, medical_leave_balance
FROM users
WHERE username IN ($USER_LIST);
EOF

if [ $? -eq 0 ]; then
    echo "Successfully updated leave balances!"
else
    echo "Failed to update leave balances."
    exit 1
fi