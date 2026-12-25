#!/usr/bin/env bash
RIG=${RIG:-/tmp/sqlghost-stand}
cd $RIG/app && HOME=$RIG/home DISPLAY=:99 NO_AT_BRIDGE=1 setsid ./dbeaver -nosplash -consoleLog -f $RIG/home/.local/share/DBeaverData/workspace6/General/Scripts/a.sql >$RIG/dbeaver.log 2>&1 &
