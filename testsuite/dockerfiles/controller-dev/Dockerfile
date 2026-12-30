# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: MIT

# Keep PLAYWRIGHT_VERSION aligned with the `playwright-ruby-client` gem pin in testsuite/Gemfile.
ARG PLAYWRIGHT_VERSION=1.65.1

# Download the Playwright browsers of the target architecture with the native Node of the build host.
# Running the Playwright downloader under QEMU (the arm64 image built on an amd64 runner) crashes with an
# illegal instruction.
FROM --platform=$BUILDPLATFORM registry.opensuse.org/opensuse/leap:16.0@sha256:613e8f412410c9e4ea2b11da08ecb27d8e87a05d7fb5d3805ba1366a469075f3 AS playwright-browsers
ARG PLAYWRIGHT_VERSION
ARG TARGETARCH
RUN zypper -n install npm-default && zypper -n clean -a
RUN npm install -g playwright@${PLAYWRIGHT_VERSION} && \
    PLAYWRIGHT_HOST_PLATFORM_OVERRIDE="ubuntu24.04-$(echo "${TARGETARCH}" | sed 's/amd64/x64/')" \
    playwright install chromium

FROM registry.opensuse.org/opensuse/leap:16.0@sha256:613e8f412410c9e4ea2b11da08ecb27d8e87a05d7fb5d3805ba1366a469075f3
# Ruby 3 devel repos
RUN zypper -n ar -f --no-gpgcheck http://download.opensuse.org/repositories/devel:/languages:/ruby/16.0/ ruby_devel

# libopenssl-3-devel is explicit: without it postgresql18-devel pulls in libressl-devel and gems built
# here (openssl, pulled in by net-ssh) link against LibreSSL, which cannot find the system CA bundle.
RUN zypper ref -f && \
    zypper -n ar --no-gpgcheck http://download.opensuse.org/repositories/systemsmanagement:/sumaform:/tools/openSUSE_Leap_16.0/ tools && \
    zypper -n install tar gzip iputils \
      gcc \
      make \
      wget \
      ruby4.0 \
      ruby4.0-devel \
      ruby4.0-devel-extra \
      python313-devel \
      autoconf \
      ca-certificates-mozilla \
      automake \
      libtool \
      apache2-worker \
      cantarell-fonts \
      git-core \
      aaa_base-extras \
      zlib-devel \
      libxslt-devel \
      mozilla-nss-tools \
      postgresql18-devel \
      chromium \
      libgbm-devel \
      nodejs-default \
      npm-default \
      openssh-server \
      openssh-clients \
      hostname \
      iproute2 \
      vim \
      libssh4 \
      libssh-devel \
      libopenssl-3-devel && \
    zypper -n clean -a
COPY etc_pam.d_sshd /etc/pam.d/sshd
CMD ssh-keygen -A && /usr/sbin/sshd -De

### Ruby 3 changes ###
RUN export GEM_PATH="/usr/lib64/ruby/gems/4.0.0"
RUN echo 'GEM_PATH="/usr/lib64/ruby/gems/4.0.0"' >> ./root/.bashrc
RUN ln -sf /usr/bin/ruby.ruby4.0 /usr/bin/ruby
RUN ln -sf /usr/bin/gem.ruby4.0 /usr/bin/gem
RUN ln -sf /usr/bin/irb.ruby4.0 /usr/bin/irb
# On Leap 16 the default /usr/bin/{rake,bundle,rdoc,ri} are ELF wrappers, which
# `ruby -S <name>` (used by the cucumber rake task, e.g. `ruby -S bundle exec
# cucumber`) cannot parse as Ruby source. Point them at the actual Ruby scripts
# (the *.ruby.ruby4.0 variants) so `ruby -S bundle`/`rake` work. ruby4.0 registers
# no update-alternatives group (single Ruby), so use symlinks instead of --set.
RUN ln -sf /usr/bin/rake.ruby.ruby4.0 /usr/bin/rake
RUN ln -sf /usr/bin/bundle.ruby.ruby4.0 /usr/bin/bundle
RUN ln -sf /usr/bin/rdoc.ruby.ruby4.0 /usr/bin/rdoc
RUN ln -sf /usr/bin/ri.ruby.ruby4.0 /usr/bin/ri

# debug
RUN ruby -v
RUN gem env

# Playwright CLI + Chromium for the Capybara Playwright driver; the browsers come from the first stage.
# NOTE: no --with-deps — Playwright only supports apt/dnf for OS deps, not zypper.
# The distro `chromium` package (installed above) provides the required shared libraries.
ARG PLAYWRIGHT_VERSION
RUN npm install -g playwright@${PLAYWRIGHT_VERSION}
COPY --from=playwright-browsers /root/.cache/ms-playwright /root/.cache/ms-playwright
ENV PLAYWRIGHT_CLI_EXECUTABLE_PATH=/usr/local/bin/playwright

ARG GEMFILE_BRANCH=master
RUN curl https://raw.githubusercontent.com/uyuni-project/uyuni/${GEMFILE_BRANCH}/testsuite/Gemfile -o Gemfile && bundle.ruby4.0 install --verbose && rm Gemfile
RUN gem list
