# Isolated Linux GTK/Xvfb runtime for driving a disposable DBeaver CE in a container (AGENTS.md "Autonomous isolated
# testing"). DBeaver itself, the plug-in ZIP, JDBC drivers and the JDK for the JDI probes are mounted read-only.
FROM python:3.12-slim
LABEL dev.sqlghost.test=1
RUN apt-get update && apt-get install -y --no-install-recommends xvfb xauth xdotool xclip openbox scrot libgtk-3-0 \
      libnss3 libxrender1 libxtst6 dbus-x11 fonts-dejavu-core ca-certificates unzip procps git \
    && apt-get clean && rm -rf /var/lib/apt/lists/*
RUN useradd -m -u 1000 qa
USER qa
WORKDIR /home/qa
