#!/usr/bin/env bash
# usage: setup.sh <plugin-jar>   (fresh copy of DBeaver in $RIG/app, fresh workspace); see README.md
set -euo pipefail
RIG=${RIG:-/tmp/sqlghost-stand}
APP=$RIG/app; rm -rf $APP $RIG/home; mkdir -p $APP; cp -r $RIG/dbeaver/. $APP/
VER=$(unzip -p "$1" META-INF/MANIFEST.MF | tr -d "\r" | sed -n "s/^Bundle-Version: //p")
cp "$1" $APP/plugins/dev.sqlghost.dbeaver_$VER.jar
echo "dev.sqlghost.dbeaver,$VER,plugins/dev.sqlghost.dbeaver_$VER.jar,4,false" >> $APP/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info
WS=$RIG/home/.local/share/DBeaverData/workspace6
printf '%s\n' -Dproduct.config.disable=true -Duser.language=en -Duser.country=US -Dosgi.nl=en_US -Duser.home=$RIG/home >> $APP/dbeaver.ini
settings=$WS/.metadata/.plugins/org.eclipse.core.runtime/.settings
mkdir -p $RIG/home/.local/share/DBeaverData; cp -r $RIG/drv/drivers $RIG/home/.local/share/DBeaverData/
mkdir -p $WS/General/.dbeaver $WS/General/Scripts $settings
printf '%s\n' eclipse.preferences.version=1 sample.database.canceled=true ui.show.tip.of.the.day.on.startup=false tipOfTheDayInitializer.notFirstRun=true ui.auto.update.check=false > $settings/org.jkiss.dbeaver.core.prefs
cp $settings/org.jkiss.dbeaver.core.prefs $settings/org.jkiss.dbeaver.ui.app.standalone.prefs
mkdir -p $WS/.metadata/.plugins/org.jkiss.dbeaver.core
cat > $WS/.metadata/.plugins/org.jkiss.dbeaver.core/drivers.xml <<X
<?xml version="1.0" encoding="UTF-8"?>
<drivers>
 <provider id="starrocks">
  <driver id="sr_local" custom="true" name="SRLocal" class="com.starrocks.cj.jdbc.Driver" url="jdbc:mysql://{host}[:{port}]/[{database}]" port="9030" description="local" supports-driver-properties="true" anonymous="false">
   <library path="$RIG/drv/drivers/maven/maven-central/com.starrocks/starrocks-connector-j-1.1.2.jar" type="jar" custom="true"/>
  </driver>
 </provider>
</drivers>
X
printf '%s\n' eclipse.preferences.version=1 completionMode=auto welcomeSeen=true providerPrompted=true completionProvider=ghost > $settings/dev.sqlghost.dbeaver.prefs
python3 -I - $WS/General ${PORT:-5433} <<'PY'
import json,sys
p=sys.argv[1]; port=sys.argv[2]
import os
kind=os.environ.get("KIND","pg")
c={"pg":{"provider":"postgresql","driver":"postgres-jdbc","name":"PG","save-password":True,"configuration":{"host":"127.0.0.1","port":port,"database":"acc","url":"jdbc:postgresql://127.0.0.1:"+port+"/acc","configurationType":"MANUAL","type":"dev","auth-model":"native","user":"sqlghost"}}}
if kind=="mysql":
    c={"pg":{"provider":"mysql","driver":"mysql8","name":"MY","save-password":True,"configuration":{"host":"127.0.0.1","port":port,"database":"acc","url":"jdbc:mysql://127.0.0.1:"+port+"/acc?useSSL=false&allowPublicKeyRetrieval=true","configurationType":"MANUAL","type":"dev","auth-model":"native","user":"sg","password":"sg"}}}
if kind=="sr":
    c={"pg":{"provider":"starrocks","driver":"sr_local","name":"SR","save-password":True,"configuration":{"host":"127.0.0.1","port":port,"database":"acc","url":"jdbc:mysql://127.0.0.1:"+port+"/acc?useSSL=false&allowPublicKeyRetrieval=true","configurationType":"MANUAL","type":"dev","auth-model":"native","user":"root","password":""}}}
custom=json.loads(os.environ.get("CUSTOM","{}"))
if custom: c["pg"]["custom-properties"]=custom
json.dump({"folders":{},"connections":c},open(p+"/.dbeaver/data-sources.json","w"))
for n in ("a.sql","b.sql"): open(p+"/Scripts/"+n,"w").write("")
json.dump({"resources":{"Scripts/"+n:{"default-datasource":"pg"} for n in ("a.sql","b.sql")}},open(p+"/.dbeaver/project-metadata.json","w"))
PY
