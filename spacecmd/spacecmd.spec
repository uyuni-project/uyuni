# SPDX-FileCopyrightText: 2026 SUSE LLC and contributors
#
# SPDX-License-Identifier: MIT

#
# spec file for package spacecmd
#
# Copyright (c) 2026 SUSE LLC
# Copyright (c) 2008-2018 Red Hat, Inc.
# Copyright (c) 2011 Aron Parsons <aronparsons@gmail.com>
#
# All modifications and additions to the file contributed by third parties
# remain the property of their copyright owners, unless otherwise agreed
# upon. The license for this file, and modifications and additions to the
# file, is the same license as for the pristine package itself (unless the
# license for the pristine package is not an Open Source License, in which
# case the license is the MIT License). An "Open Source License" is a
# license that conforms to the Open Source Definition (Version 1.9)
# published by the Open Source Initiative.

# Please submit bugfixes or comments via https://bugs.opensuse.org/
#

# The productprettyname macros is controlled in the prjconf. If not defined, we fallback here
%{!?productprettyname: %global productprettyname Uyuni}

%if ! (0%{?fedora} || 0%{?rhel})
%{!?python_sitelib: %global python_sitelib %(python -c "from distutils.sysconfig import get_python_lib; print(get_python_lib())")}
%{!?python_sitearch: %global python_sitearch %(python -c "from distutils.sysconfig import get_python_lib; print(get_python_lib(1))")}
%if "%{_vendor}" == "debbuild"
%global __python %{_bindir}/python3
%global python_sitelib %(python -c "import sysconfig as s; print(s.get_paths('deb_system').get('purelib'))")
%endif
%endif

%if 0%{?fedora} || 0%{?suse_version} > 1320 || 0%{?rhel} >= 8 || "%{_vendor}" == "debbuild"
%global build_py3   1
%if "%{_vendor}" != "debbuild"
%global python_sitelib %{python3_sitelib}
%endif
%endif

%if 0%{?fedora} || 0%{?rhel} >= 8
%global python2prefix python2
%else
%global python2prefix python
%endif

Name:           spacecmd
Version:        5.3.3
Release:        0
Summary:        Command-line interface to %{productprettyname} servers
License:        GPL-3.0-or-later
URL:            https://github.com/uyuni-project/uyuni
#!CreateArchive: %{name}
Source:         https://github.com/spacewalkproject/spacewalk/archive/%{name}-%{version}.tar.gz

BuildRequires:  make
Requires:       file
%if "%{_vendor}" == "debbuild"
Packager:       Uyuni packagers <devel@lists.uyuni-project.org>
# FIXME: use correct group or remove it, see "https://en.opensuse.org/openSUSE:Package_group_guidelines"
Group:          admin
%else
# FIXME: use correct group or remove it, see "https://en.opensuse.org/openSUSE:Package_group_guidelines"
Group:          Applications/System
%endif
%if 0%{?fedora} || 0%{?rhel} || 0%{?suse_version} >= 1210 || "%{_vendor}" == "debbuild"
BuildArch:      noarch
%endif
%if "%{_vendor}" == "debbuild" || 0%{?rhel}
BuildRequires:  gettext
%endif
%if "%{_vendor}" == "debbuild"
BuildRequires:  intltool
%endif

%if 0%{?build_py3}
BuildRequires:  python3
Requires:       python3
Requires:       python3-dateutil
Requires:       python3-rpm
%if 0%{?suse_version}
BuildRequires:  fdupes
%endif
%if "%{_vendor}" == "debbuild"
BuildRequires:  python3-dev
%else
BuildRequires:  python3-devel
BuildRequires:  python3-rpm-macros
%endif
%else
BuildRequires:  %{python2prefix}
Requires:       %{python2prefix}
Requires:       %{python2prefix}-dateutil
Requires:       %{python2prefix}-simplejson
%if "%{_vendor}" == "debbuild"
BuildRequires:  %{python2prefix}-dev
%else
BuildRequires:  %{python2prefix}-devel
%endif
%if "%{_vendor}" == "debbuild"
Requires:       python-rpm
%else
Requires:       rpm-python
%endif
%if 0%{?suse_version}
BuildRequires:  python-xml
Requires:       python-xml
%endif
%endif

%description
spacecmd is a command-line interface to %{productprettyname} servers

%prep
%setup -q

%build
# nothing to build

%install
mkdir -p %{buildroot}%{_bindir}

%if 0%{?build_py3}
    sed -i 's|#!%{_bindir}/python|#!%{_bindir}/python3|' ./src/bin/spacecmd
%endif
install -p -m0755 src/bin/spacecmd %{buildroot}%{_bindir}/

mkdir -p %{buildroot}%{_sysconfdir}
touch %{buildroot}%{_sysconfdir}/spacecmd.conf

mkdir -p %{buildroot}%{_sysconfdir}/bash_completion.d
install -p -m0644 src/misc/spacecmd-bash-completion %{buildroot}%{_sysconfdir}/bash_completion.d/spacecmd

mkdir -p %{buildroot}%{python_sitelib}/spacecmd
install -p -m0644 src/spacecmd/*.py %{buildroot}%{python_sitelib}/spacecmd/
%if ! 0%{?build_py3}
rm %{buildroot}%{python_sitelib}/spacecmd/gitsource.py
%endif

mkdir -p %{buildroot}%{_mandir}/man1
gzip -c src/doc/spacecmd.1 > %{buildroot}%{_mandir}/man1/spacecmd.1.gz

touch %{buildroot}%{python_sitelib}/spacecmd/__init__.py
chmod 0644 %{buildroot}%{python_sitelib}/spacecmd/__init__.py

%if 0%{?suse_version}
%if 0%{?build_py3}
python3 -m compileall -q %{buildroot}/%{python_sitelib}
python3 -O -m compileall -q %{buildroot}/%{python_sitelib}
%fdupes %{buildroot}/%{python_sitelib}
%else
%py_compile -O %{buildroot}/%{python_sitelib}
%endif
%endif

make -C po install PREFIX=%{buildroot}
%find_lang spacecmd

%files -f spacecmd.lang
%{_bindir}/spacecmd
%{python_sitelib}/spacecmd/
%ghost %config %{_sysconfdir}/spacecmd.conf
%dir %{_sysconfdir}/bash_completion.d
%{_sysconfdir}/bash_completion.d/spacecmd
%license src/doc/COPYING
%doc src/doc/README
%if 0%{?build_py3}
%doc src/doc/git-sources.md
%endif
%{_mandir}/man1/spacecmd.1%{?ext_man}

%changelog
